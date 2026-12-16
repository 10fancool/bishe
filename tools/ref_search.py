#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
文献检索与参考文献生成器（Crossref 开放接口，无需 API Key）

用途
    按开题报告的研究方向自动检索真实文献，输出可直接粘贴的 GB/T 7714-2015 条目。
    只使用 Crossref 公开元数据，不抓取知网/万方页面，不编造任何条目。

用法
    python ref_search.py                          # 跑内置 5 组检索式
    python ref_search.py -q "spring cloud microservice" -n 5
    python ref_search.py -y 2019 -n 8 --out refs.md
    python ref_search.py --mailto you@qq.com      # 建议填邮箱，Crossref 会给更稳的配额
    python ref_search.py --cn                     # 只打印中文库（知网/万方）专业检索式

输出
    refs.md    Markdown 表格：条目 / DOI / 年份 / 来源检索式（便于人工筛选）
    refs.txt   纯 GB/T 7714 条目，按序号排列，可直接粘进开题报告
    refs.json  原始元数据，便于复核

注意
    Crossref 对中文期刊（如《电脑知识与技术》《福建电脑》）覆盖有限，
    中文文献请用脚本打印的知网/万方专业检索式在数据库内检索后手工补录。
    脚本不会替你判断文献质量，只保证“条目真实存在、有 DOI 可核验”。
"""

import argparse
import json
import re
import sys
import time
import urllib.parse
import urllib.request

API = "https://api.crossref.org/works"

# 与开题报告研究点对应的检索方向
# (标签, Crossref 检索式, 标题必须命中的关键词——用来剔除同词异义的跑题条目)
QUERIES = [
    ("分布式与跨服务一致性",
     "microservice distributed transaction consistency inventory order",
     ["consistency", "transaction", "saga", "tcc"]),
    ("微服务架构与业务系统",
     "spring cloud microservice architecture management information system",
     ["microservice", "micro-service", "service architecture"]),
    ("并发控制与库存超卖",
     "concurrency control inventory overselling stock",
     ["inventory", "stock control", "overselling", "concurrency control"]),
    ("权限模型与数据范围",
     "role based access control data scope authorization",
     ["access control", "rbac", "authorization", "permission"]),
    ("订单状态机与业务流程",
     "finite state machine order processing workflow e-commerce",
     ["state machine", "statechart", "finite state", "order processing"]),
    ("视光与眼镜零售信息化",
     "optometry electronic health record refraction clinic management system",
     ["optometry", "refraction", "optical store", "optical retail", "vision care"]),
]

# 明显不属于学术正文的条目
TITLE_BLACKLIST = (
    "corrigendum", "erratum", "retraction", "editorial", "preface",
    "foreword", "table of contents", "call for papers", "index",
)

# 同词异义噪音（stock 价格、shopper 行为、教学改革等）
TITLE_NOISE = (
    "stock price", "stock market", "shopper", "fashion", "atmospherics",
    "teaching reform", "curriculum", "students", "education", "classroom",
)

# 知网 / 万方专业检索式（中文文献用这个，在数据库“专业检索”框里粘贴）
CN_QUERIES = [
    ("微服务与业务系统",
     "(SU='微服务' OR SU='Spring Cloud' OR SU='SpringBoot') AND (SU='订单' OR SU='库存' OR SU='管理系统')"),
    ("并发与库存一致性",
     "(SU='并发控制' OR SU='超卖' OR SU='库存一致性' OR SU='分布式事务') AND (SU='电商' OR SU='零售' OR SU='订单')"),
    ("权限与数据范围",
     "(SU='RBAC' OR SU='权限模型' OR SU='数据权限' OR SU='访问控制') AND (SU='管理系统' OR SU='信息系统')"),
    ("订单状态机与流程",
     "(SU='状态机' OR SU='订单状态' OR SU='业务流程') AND (SU='订单' OR SU='交易')"),
    ("视光行业信息化",
     "(SU='验光' OR SU='视光' OR SU='眼镜' OR SU='屈光') AND (SU='信息系统' OR SU='管理系统' OR SU='数字化')"),
]

TYPE_TAG = {
    "journal-article": "J",
    "proceedings-article": "C",
    "book-chapter": "M",
    "book": "M",
    "dissertation": "D",
    "report": "R",
    "posted-content": "Z",
}


# 只保留期刊论文与会议论文，排除预印本、书章、报告等噪音源
TYPE_FILTER = "type:journal-article,type:proceedings-article"

# 判断标题相关性时忽略的通用词
STOPWORDS = {
    "based", "using", "study", "research", "system", "systems", "design",
    "analysis", "approach", "method", "application", "review", "case",
    "towards", "toward", "via", "with", "from", "into",
}


def keywords_of(query):
    """从检索式里取出用于校验的关键词。"""
    words = re.findall(r"[a-zA-Z]{4,}", query.lower())
    return [w for w in words if w not in STOPWORDS]


def relevant(item, must, strict=False):
    """标题必须命中 must 中任一关键词，且不含黑名单/噪音词。"""
    title = clean((item.get("title") or [""])[0]).lower()
    if not title:
        return False
    if any(w in title for w in TITLE_BLACKLIST):
        return False
    if any(w in title for w in TITLE_NOISE):
        return False
    # 标题里出现西里尔字母等非拉丁文字时跳过（多为非英文期刊，读不懂也用不上）
    if re.search(r"[\u0400-\u04FF\u4E00-\u9FFF]", title):
        return False
    hits = sum(1 for k in must if k in title)
    return hits >= 2 if strict else hits >= 1


def fetch(query, rows=10, year_from=None, mailto=None, timeout=25):
    """调用 Crossref，返回原文条目列表。"""
    params = {
        "query.bibliographic": query,
        "rows": str(max(rows * 4, 20)),  # 多取一些，前端再按相关性筛
        "select": "DOI,title,author,container-title,issued,volume,issue,page,type,publisher,score",
        "sort": "relevance",
        "filter": TYPE_FILTER,
    }
    if year_from:
        params["filter"] += f",from-pub-date:{year_from}-01-01"
    if mailto:
        params["mailto"] = mailto
    url = API + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={
        "User-Agent": f"ref-search/1.0 (mailto:{mailto or 'anonymous@example.com'})",
        "Accept": "application/json",
    })
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    return data["message"]["items"]


def clean(text):
    """去 HTML 标签、压缩空白。"""
    if text is None:
        return ""
    text = re.sub(r"<[^>]+>", "", str(text))
    return re.sub(r"\s+", " ", text).strip()


def cn_name(given, family):
    """英文姓名 → GB/T 7714 的“姓 名缩写”形式，如 Smith J.。"""
    given = clean(given)
    family = clean(family)
    if not family:
        return given
    initials = " ".join(p[0].upper() for p in re.split(r"[\s\-]+", given) if p)
    return f"{family} {initials}".strip()


def authors_gbt(authors, limit=3):
    """作者串：最多列 3 人，超出用 et al.。"""
    names = []
    for a in authors or []:
        if a.get("family") or a.get("given"):
            names.append(cn_name(a.get("given"), a.get("family")))
        elif a.get("name"):
            names.append(clean(a["name"]))
    if not names:
        return ""
    if len(names) > limit:
        return ", ".join(names[:limit]) + ", et al"
    return ", ".join(names)


def gbt7714(item):
    """组装一条 GB/T 7714-2015 条目。"""
    title = clean((item.get("title") or [""])[0]).rstrip(".")
    if not title:
        return None

    authors = authors_gbt(item.get("author"))
    container = clean((item.get("container-title") or [""])[0])
    year = ""
    issued = item.get("issued", {}).get("date-parts") or [[None]]
    if issued and issued[0] and issued[0][0]:
        year = str(issued[0][0])

    tag = TYPE_TAG.get(item.get("type", ""), "Z")
    volume = clean(item.get("volume"))
    issue = clean(item.get("issue"))
    page = clean(item.get("page")).replace("-", "-")
    doi = clean(item.get("DOI"))

    head = f"{authors}. {title}[{tag}]. " if authors else f"{title}[{tag}]. "
    if tag == "J" and container:
        body = f"{container}, {year}"
        if volume:
            body += f", {volume}"
        if issue:
            body += f"({issue})"
        if page:
            body += f": {page}"
        body += "."
    elif tag in ("C", "M") and container:
        body = f"{container}, {year}."
    else:
        body = f"{clean(item.get('publisher')) or container}, {year}." if (container or item.get("publisher")) else f"{year}."
    tail = f" DOI:{doi}." if doi else ""
    return (head + body + tail).replace(" .", ".").replace("..", ".")


def collect(queries, rows, year_from, mailto, strict=False, pause=1.0):
    """按检索式逐个取数，按 DOI 去重，并按标题相关性过滤。"""
    seen, out = set(), []
    for label, q, must in queries:
        try:
            items = fetch(q, rows=rows, year_from=year_from, mailto=mailto)
        except Exception as e:
            print(f"  [跳过] {label}: {type(e).__name__} {e}", file=sys.stderr)
            continue
        items = [it for it in items if relevant(it, must, strict)]
        items.sort(key=lambda it: it.get("score", 0), reverse=True)
        got = 0
        for it in items:
            if got >= rows:
                break
            doi = clean(it.get("DOI")).lower()
            if doi and doi in seen:
                continue
            ref = gbt7714(it)
            if not ref:
                continue
            seen.add(doi)
            parts = (it.get("issued", {}).get("date-parts") or [[None]])[0]
            out.append({
                "label": label, "query": q, "ref": ref, "doi": doi,
                "year": parts[0] if parts else None,
                "score": round(it.get("score", 0), 1),
                "raw": it,
            })
            got += 1
        print(f"  [完成] {label}: 取到 {got} 条")
        time.sleep(pause)  # 控制请求频率
    return out


def write_outputs(items, out_prefix):
    md, txt, js = out_prefix + ".md", out_prefix + ".txt", out_prefix + ".json"

    with open(txt, "w", encoding="utf-8") as f:
        for i, it in enumerate(items, 1):
            f.write(f"[{i}] {it['ref']}\n")

    with open(md, "w", encoding="utf-8") as f:
        f.write("# 参考文献检索结果\n\n")
        f.write("> 由 ref_search.py 从 Crossref 获取，条目真实存在，DOI 可核验。\n")
        f.write("> **使用前请逐条打开 DOI 确认内容与你的课题相关**，不要把不相关的条目硬塞进开题报告。\n\n")
        f.write("| # | 年份 | GB/T 7714 条目 | DOI | 检索方向 |\n|---|---|---|---|---|\n")
        for i, it in enumerate(items, 1):
            f.write(f"| {i} | {it['year'] or ''} | {it['ref']} | {it['doi']} | {it['label']} |\n")
        f.write("\n## 纯文本（可直接粘贴）\n\n```\n")
        for i, it in enumerate(items, 1):
            f.write(f"[{i}] {it['ref']}\n")
        f.write("```\n")

    with open(js, "w", encoding="utf-8") as f:
        json.dump([{k: it[k] for k in ("label", "query", "ref", "doi", "year", "score")}
                   for it in items], f, ensure_ascii=False, indent=2)

    return md, txt, js


def print_cn_queries():
    print("\n中文文献：数据库（知网/万方/维普）→ 高级检索 → 专业检索，粘贴下列表达式")
    print("时间范围建议 2021-2026；来源类别勾选“北大核心/CSSCI”可提高质量\n")
    for label, expr in CN_QUERIES:
        print(f"【{label}】\n{expr}\n")


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")

    p = argparse.ArgumentParser(description="Crossref 文献检索与 GB/T 7714 条目生成")
    p.add_argument("-q", "--query", help="自定义检索式（不填则跑内置 5 组方向）")
    p.add_argument("-n", "--limit", type=int, default=5, help="每组检索式取几条，默认 5")
    p.add_argument("-y", "--year-from", type=int, default=2021, help="起始年份，默认 2021")
    p.add_argument("--out", default="refs", help="输出文件名前缀，默认 refs")
    p.add_argument("--mailto", default=None, help="你的邮箱，Crossref 用于联系（可选）")
    p.add_argument("--strict", action="store_true", help="标题须命中两个以上关键词，精度更高、条数更少")
    p.add_argument("--cn", action="store_true", help="只打印中文库专业检索式")
    args = p.parse_args()

    if args.cn:
        print_cn_queries()
        return

    queries = [(args.query, args.query, keywords_of(args.query))] if args.query else QUERIES
    print(f"开始检索：{len(queries)} 组，每组最多 {args.limit} 条，起始年份 {args.year_from}")
    items = collect(queries, args.limit, args.year_from, args.mailto, args.strict)

    if not items:
        print("没有取到结果。检查网络，或把 --year-from 调早一些。", file=sys.stderr)
        return

    md, txt, js = write_outputs(items, args.out)
    print(f"\n共 {len(items)} 条，已写入：\n  {md}\n  {txt}\n  {js}")
    print("\n下一步：打开 refs.md 逐条核对 DOI 与主题相关性，挑 10 条左右粘进开题报告。")
    print_cn_queries()


if __name__ == "__main__":
    main()
