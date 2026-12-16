from pathlib import Path
from html import escape
import sys

OUT = Path(__file__).resolve().parent / 'authors'
OUT.mkdir(exist_ok=True)
FONT = '微软雅黑'
BG = '#FCFCFA'
INK = '#18263A'
MUTED = '#69788C'
INDIGO = '#1E3C78'
GREEN = '#519D78'
PALE = '#F0F2F4'
LINE = '#D8DEE6'
WHITE = '#FFFFFF'

TOKENS = {
    'home': 'NIIqbNXRLojE1nxx1U9cQzUqnMc',
    'shop': 'BMFBbgPjooLBv9x7bI1c03u5nPg',
    'booking': 'G673bU6DSocOwNxxMpecomDOnFd',
    'report_customer': 'VP5AbMHYRoHNMKx2PdfclbuAnyd',
    'todo': 'Qo2bbCrfqoQHfbxRwbbcxjHwnoc',
    'optometry': 'XQ9QbQsAqoc9Q8x9wiHcIZ17nkf',
    'orders': 'N73JbzngKo9a4QxiZnicShTfnkh',
    'admin_home': 'I4prbAKSDoM1nexeYE7cU9Hbntz',
    'admin_report': 'SL0cbDrOKo199PxAJflc8CTjnTb',
    'stores': 'MqHibLcJSo9UNRx1n6bczWBsnDg',
}


def citation(ids):
    return f'<!-- citation: {ids} -->' if ids else ''


def txt(x, y, w, h, value, size=18, color=INK, bold=False, align='left', valign='top',
        line='multiple:2', ids=None, wrap=True):
    paragraphs = [value] if isinstance(value, str) else value
    ps = ''.join(f'<p>{escape(str(p))}</p>' for p in paragraphs)
    return (
        f'{citation(ids)}<shape type="text" topLeftX="{x}" topLeftY="{y}" width="{w}" height="{h}">'
        f'<content textType="body" fontSize="{size}" fontFamily="{FONT}" color="{color}" '
        f'bold="{str(bold).lower()}" textAlign="{align}" verticalAlign="{valign}" '
        f'lineSpacing="{line}" autoFit="no-auto-fit" wrap="{str(wrap).lower()}">{ps}</content></shape>'
    )


def rect(x, y, w, h, fill=PALE, border=LINE, shape='rect'):
    border_xml = f'<border color="{border}" width="1"/>' if border else ''
    return (f'<shape type="{shape}" topLeftX="{x}" topLeftY="{y}" width="{w}" height="{h}">'
            f'<fill><fillColor color="{fill}"/></fill>{border_xml}</shape>')


def node(x, y, w, h, label, ids=None, fill=PALE, size=17, shape='rect'):
    return (rect(x, y, w, h, fill=fill, shape=shape) +
            txt(x + 8, y + 5, w - 16, h - 10, label, size=size, bold=True, align='center',
                valign='middle', line='multiple:1.5', ids=ids))


def arrow(x1, y1, x2, y2, color=MUTED, width=1.5):
    return (f'<line startX="{x1}" startY="{y1}" endX="{x2}" endY="{y2}">'
            f'<border color="{color}" width="{width}"/>'
            f'<endArrow type="arrow" widthScale="sm" heightScale="sm"/></line>')


def hline(x, y, w, color=LINE, width=1):
    return f'<line startX="{x}" startY="{y}" endX="{x + w}" endY="{y}"><border color="{color}" width="{width}"/></line>'


def vline(x, y, h, color=LINE, width=1):
    return f'<line startX="{x}" startY="{y}" endX="{x}" endY="{y + h}"><border color="{color}" width="{width}"/></line>'


def img(token, x, y, w, h):
    return (f'<img src="{token}" topLeftX="{x}" topLeftY="{y}" width="{w}" height="{h}">'
            f'<border color="{LINE}" width="1"/></img>')


def caption(x, y, w, label, ids=None):
    return txt(x, y, w, 22, label, size=14, color=MUTED, line='multiple:1.5', ids=ids)


def table(x, y, w, h, rows, col_widths, ids=None, font_size=16):
    cols = ''.join(f'<col width="{cw}"/>' for cw in col_widths)
    trs = []
    for r_idx, row in enumerate(rows):
        tds = []
        for cell in row:
            if r_idx == 0:
                fill = f'<fill><fillColor color="{INDIGO}"/></fill>'
                color = WHITE
                bold = 'true'
            else:
                fill = ''
                color = INK
                bold = 'false'
            tds.append(
                f'<td>{fill}<content textType="body" fontSize="{font_size}" fontFamily="{FONT}" '
                f'color="{color}" bold="{bold}" textAlign="left" verticalAlign="middle" '
                f'lineSpacing="multiple:1.5" autoFit="no-auto-fit"><p>{escape(cell)}</p></content></td>'
            )
        trs.append(f'<tr>{"".join(tds)}</tr>')
    return (f'{citation(ids)}<table topLeftX="{x}" topLeftY="{y}" width="{w}" height="{h}">'
            f'<colgroup>{cols}</colgroup>{"".join(trs)}</table>')


def notes(items):
    ps = ''.join(f'{citation(ids)}<p>{escape(text)}</p>' for text, ids in items)
    return f'<note><content textType="body">{ps}</content></note>'


def header(num, section, title, title_ids=None):
    return ''.join([
        txt(64, 18, 500, 22, section, size=14, color=GREEN, bold=True, line='multiple:1.5'),
        txt(64, 46, 832, 48, title, size=32, color=INK, bold=True, line='multiple:1.5', ids=title_ids),
        hline(64, 104, 832),
        hline(64, 505, 832),
        txt(64, 512, 520, 20, '明亮视光｜毕业设计答辩', size=14, color=MUTED, line='multiple:1.5'),
        txt(792, 512, 104, 20, f'{num:02d} / 15', size=14, color=MUTED, align='right', line='multiple:1.5')
    ])


def make_slide(num, section, title, body, note_items, title_ids=None):
    return (f'<slide><style><fill><fillColor color="{BG}"/></fill></style><data>'
            f'{header(num, section, title, title_ids)}{body}</data>{notes(note_items)}</slide>')


def page01():
    body = ''.join([
        txt(60, 72, 370, 150, ['明亮视光连锁眼镜门店', '验光配镜管理系统'], size=34, bold=True,
            line='multiple:1.35', ids='[1]'),
        txt(62, 238, 340, 38, '毕业设计答辩｜系统设计与项目实现', size=19, color=GREEN, bold=True,
            line='multiple:1.5'),
        hline(62, 300, 82, color=INDIGO, width=3),
        txt(62, 322, 330, 70, '围绕顾客服务、门店作业与总部运营，构建统一的验光配镜业务链路。',
            size=18, color=MUTED, ids='[28]'),
        img(TOKENS['home'], 448, 74, 448, 280),
        caption(448, 362, 448, '顾客端首页｜当前项目真实运行截图', '[1]'),
        txt(62, 438, 350, 30, '顾客服务　·　门店作业　·　总部运营', size=17, color=INDIGO,
            bold=True, ids='[2]'),
        hline(62, 493, 834),
        txt(62, 505, 500, 22, '毕业设计项目介绍', size=14, color=MUTED, line='multiple:1.5'),
        txt(792, 505, 104, 22, '01 / 15', size=14, color=MUTED, align='right', line='multiple:1.5')
    ])
    return (f'<slide><style><fill><fillColor color="{BG}"/></fill></style><data>{body}</data>'
            f'{notes([
                ("本项目是明亮视光连锁眼镜门店验光配镜管理系统，本次汇报聚焦系统设计与项目实现。", "[1]"),
                ("系统把顾客服务、门店作业和总部运营放入同一条业务链路，同时保留不同角色的操作边界。", "[28]"),
                ("右侧是当前项目的顾客端首页截图，后续功能页也都来自本次实际运行。", "[1]"),
                ("接下来先介绍项目定位，再展开架构、核心功能、关键设计与验证结果。", None)
            ])}</slide>')


def page02():
    body = ''.join([
        txt(64, 128, 70, 32, '01', size=22, color=GREEN, bold=True),
        txt(132, 126, 270, 32, '顾客服务', size=21, bold=True),
        txt(132, 162, 270, 68, '预约、选购、验光报告与订单查询，覆盖顾客配镜旅程。', size=17, color=MUTED, ids='[6]'),
        hline(64, 230, 338),
        txt(64, 248, 70, 32, '02', size=22, color=GREEN, bold=True),
        txt(132, 246, 270, 32, '门店作业', size=21, bold=True),
        txt(132, 282, 270, 68, '验光、复核、加工、库存与交付，承接门店专业流程。', size=17, color=MUTED, ids='[8]'),
        hline(64, 350, 338),
        txt(64, 368, 70, 32, '03', size=22, color=GREEN, bold=True),
        txt(132, 366, 270, 32, '总部运营', size=21, bold=True),
        txt(132, 402, 270, 68, '门店、会员、营收与权限治理，形成连锁管理视角。', size=17, color=MUTED, ids='[9]'),
        img(TOKENS['stores'], 440, 130, 456, 285),
        caption(440, 423, 456, '图 1｜总部端门店管理，界面数据为演示数据', '[27]'),
        txt(440, 454, 456, 34, '设计目标：统一业务链路，保留角色边界。', size=18, color=INDIGO, bold=True, ids='[28]')
    ])
    return make_slide(2, '01 项目定位', '三类角色共享同一条验光配镜业务链路', body, [
        ('项目的设计目标不是简单堆叠功能，而是把顾客、门店和总部连接到同一条业务链路。', '[28]'),
        ('顾客侧覆盖预约、选购、报告和订单，门店侧承接验光、复核、加工与交付。', '[6][8]'),
        ('总部侧负责门店、会员、营收与权限治理，图中展示的是三家演示门店，不代表真实经营规模。', '[9][27]'),
        ('这一划分为后续的系统架构和权限设计提供了明确边界。', None)
    ], '[28]')


def page03():
    labels = [
        ('预约验光', 'Appointment', '[13]'),
        ('验光建档', 'OptometryRecord', '[14]'),
        ('高风险复核', 'ReviewStatus', '[17]'),
        ('订单支付', 'OrderMain', '[15]'),
        ('加工质检', 'LabProcessNode', '[11]'),
        ('取镜完成', 'PickupStatus', '[10][15]')
    ]
    parts = []
    xs = [58, 202, 346, 490, 634, 778]
    for i, ((label, entity, ids), x) in enumerate(zip(labels, xs)):
        parts.append(node(x, 156, 124, 78, label, ids=ids, fill=PALE if i != 2 else '#E7F0EA', size=16))
        parts.append(txt(x, 244, 124, 28, entity, size=14, color=MUTED, align='center', line='multiple:1.5'))
        if i < len(xs) - 1:
            parts.append(arrow(x + 124, 195, xs[i + 1], 195))
    parts.extend([
        txt(64, 306, 832, 34, '订单主状态机', size=20, color=INDIGO, bold=True),
        txt(64, 348, 832, 70, '待审核 → 待支付 → 待加工 → 加工中 → 质检 / 包装 → 待取镜 → 已完成',
            size=19, color=INK, bold=True, align='center', valign='middle', ids='[10]'),
        hline(128, 428, 704, color=GREEN, width=2),
        txt(104, 446, 752, 38, '仅待审核与待支付允许取消；高风险处方才进入店长复核。',
            size=17, color=MUTED, align='center', ids='[10][17]')
    ])
    body = ''.join(parts)
    return make_slide(3, '02 业务闭环', '从预约到取镜，业务状态沿主线持续推进', body, [
        ('整条主线从预约开始，经过验光建档、订单支付、加工质检，最终完成取镜。', '[10][13][14]'),
        ('处方复核不是所有订单的固定动作，只有命中高风险规则的验光单才进入店长复核。', '[17]'),
        ('订单状态集中在状态机中定义，避免在不同业务代码里任意修改状态。', '[10]'),
        ('每个阶段都有对应的数据对象支撑，因此流程推进能够留下可查询的记录。', '[11][13][14][15]')
    ], '[10][13][14]')


def page04():
    parts = [
        node(82, 128, 210, 62, '顾客端 :5181', ids='[2]', size=18),
        node(375, 128, 210, 62, '门店端 :5182', ids='[2]', size=18),
        node(668, 128, 210, 62, '总部端 :5183', ids='[2]', size=18),
        arrow(187, 190, 425, 232), arrow(480, 190, 480, 232), arrow(773, 190, 535, 232),
        node(360, 232, 240, 62, '统一网关 :8080', ids='[22]', fill='#E7F0EA', size=19)
    ]
    services = [('用户服务\n:8081', 62), ('门店服务\n:8082', 232), ('交易服务\n:8083', 402), ('库存服务\n:8084', 572), ('智能体服务\n:8085', 742)]
    for label, x in services:
        parts.append(arrow(480, 294, x + 78, 348))
        parts.append(node(x, 348, 156, 68, label.split('\n'), ids='[3][22]', size=16))
    parts.extend([
        arrow(480, 416, 480, 442),
        node(360, 442, 240, 44, 'MySQL :3306', ids='[29]', fill='#FFFFFF', size=17),
        txt(64, 320, 250, 26, 'API 前缀按业务域路由', size=15, color=MUTED, ids='[22]')
    ])
    return make_slide(4, '03 系统架构', '三端前端通过统一网关访问六个后端服务', ''.join(parts), [
        ('三个前端分别面向顾客、门店和总部，通过统一网关访问后端能力。', '[2][22]'),
        ('网关按用户、门店、交易、库存和智能体等业务域转发请求，本地还运行网关自身，共六个服务进程。', '[3][22]'),
        ('公共模块与上述模块共同组成 Maven 工程，本地数据服务使用 MySQL。', '[3][29]'),
        ('这种结构让前端入口、网关路由和业务模块之间的关系保持清晰。', None)
    ], '[2][3][22]')


def page05():
    rows = [
        ['层级', '技术选型', '项目中的职责'],
        ['后端基础', 'Java 17 · Spring Boot 3.2.5', '承载各业务模块与接口实现'],
        ['微服务', 'Spring Cloud · Alibaba · Gateway', '组织服务路由与模块协作'],
        ['数据与接口', 'MyBatis-Plus · JWT · Knife4j', '数据访问、登录令牌与接口文档'],
        ['前端应用', 'Vue 3 · Vite · Element Plus', '构建顾客端、门店端与总部端'],
        ['可视化与工程化', 'ECharts · npm workspaces · Maven', '图表展示与多应用、多模块管理']
    ]
    body = ''.join([
        table(64, 132, 832, 300, rows, [160, 330, 342], ids='[3][4][5]', font_size=16),
        txt(96, 454, 768, 34, '前端按 workspace 管理三端，后端按 Maven 模块划分业务边界。',
            size=18, color=INDIGO, bold=True, align='center', ids='[3][4]')
    ])
    return make_slide(5, '04 技术栈', '工程栈围绕微服务、三端应用与可维护性组织', body, [
        ('后端以 Java 17 和 Spring Boot 3.2.5 为基础，使用 Spring Cloud 体系组织微服务。', '[5]'),
        ('数据访问、登录令牌和接口文档分别由 MyBatis-Plus、JWT 与 Knife4j 支撑。', '[5]'),
        ('三个前端都采用 Vue 3、Vite 和 Element Plus，总部图表使用 ECharts。', '[4]'),
        ('工程上前端使用 npm workspaces，后端使用 Maven 多模块，便于统一管理与分模块维护。', '[3][4]')
    ])


def page06():
    body = ''.join([
        img(TOKENS['booking'], 64, 128, 400, 250),
        img(TOKENS['shop'], 496, 128, 400, 250),
        caption(64, 386, 400, '图 2｜预约验光：预约记录与门店地图', '[6]'),
        caption(496, 386, 400, '图 3｜选购配镜：商品、规格与库存状态', '[6]'),
        txt(64, 424, 400, 56, '预约页集中呈现既有预约、日期与门店选择入口。', size=17, color=INK, ids='[6]'),
        txt(496, 424, 400, 56, '选购页按取镜门店展示商品规格、价格与库存状态。', size=17, color=INK, ids='[6]')
    ])
    return make_slide(6, '05 顾客端功能', '顾客在同一入口完成门店选择、预约与选购', body, [
        ('顾客端把预约验光和选购配镜放在同一服务入口中，减少在不同页面之间查找信息。', '[6]'),
        ('左图是当前预约页面，可以看到既有预约、日期和门店地图。', '[6]'),
        ('右图是选购页面，商品规格、价格、库存状态和取镜门店集中展示。', '[6]'),
        ('页面中的商品与业务数据均为演示数据，主要用于说明系统实际界面与信息组织。', None)
    ], '[6]')


def page07():
    body = ''.join([
        img(TOKENS['report_customer'], 64, 124, 560, 350),
        caption(64, 480, 560, '图 4｜顾客端验光报告，页面数据为演示数据', '[7]'),
        txt(664, 136, 232, 30, '处方信息', size=20, color=INDIGO, bold=True),
        txt(664, 172, 232, 68, '展示处方号、验光日期、有效期与验光方式。', size=17, color=MUTED, ids='[7]'),
        hline(664, 240, 232),
        txt(664, 258, 232, 30, '双眼参数', size=20, color=INDIGO, bold=True),
        txt(664, 294, 232, 68, '集中呈现屈光参数、瞳距、单眼瞳距与瞳高。', size=17, color=MUTED, ids='[7]'),
        hline(664, 362, 232),
        txt(664, 380, 232, 30, '变化趋势', size=20, color=INDIGO, bold=True),
        txt(664, 416, 232, 68, '通过趋势图观察等效球镜变化，形成连续档案。', size=17, color=MUTED, ids='[7]')
    ])
    return make_slide(7, '05 顾客端功能', '验光结果从专业记录转化为可追踪的个人档案', body, [
        ('验光报告页把专业验光记录转化为顾客可查看的个人档案。', '[7]'),
        ('页面既展示本次处方信息，也保留双眼屈光参数、瞳距和瞳高等关键数据。', '[7]'),
        ('下方的趋势图用于观察等效球镜变化，让单次记录延伸为连续档案。', '[7]'),
        ('后端验光实体还记录复核状态、草稿版本和更正关系，原验光记录不会被直接覆盖。', '[14]')
    ], '[7]')


def page08():
    body = ''.join([
        img(TOKENS['todo'], 64, 128, 400, 250),
        img(TOKENS['optometry'], 496, 128, 400, 250),
        caption(64, 386, 400, '图 5｜门店今日待办，界面数据为演示数据', '[8]'),
        caption(496, 386, 400, '图 6｜验光工作台：结构化专业录入', '[8][14]'),
        txt(64, 424, 400, 56, '待办页聚合处方复核、预约、加工与取镜任务。', size=17, color=INK, ids='[8]'),
        txt(496, 424, 400, 56, '验光页录入 OD / OS、瞳距、眼压与备注等信息。', size=17, color=INK, ids='[14]')
    ])
    return make_slide(8, '06 门店端功能', '门店以待办聚合任务，以验光工作台承接专业操作', body, [
        ('门店端首先通过今日待办聚合不同岗位需要关注的任务。', '[8]'),
        ('左图可以看到待复核处方、预约、待加工和待取镜等入口及数量。', '[8]'),
        ('右图是验光工作台，右眼、左眼、瞳距、眼压和备注都采用结构化录入。', '[14]'),
        ('验光记录同时保存风险、复核、版本与更正信息，为后续质控和追溯提供数据基础。', '[14]')
    ], '[8][14]')


def page09():
    state_text = ['待审核', '↓', '待支付', '↓', '待加工', '↓', '加工中', '↓', '质检 / 包装', '↓', '待取镜', '↓', '已完成']
    body = ''.join([
        img(TOKENS['orders'], 64, 128, 480, 300),
        caption(64, 436, 480, '图 7｜门店订单管理，界面数据为演示数据', '[8]'),
        txt(584, 132, 312, 32, '订单主状态机', size=20, color=INDIGO, bold=True, ids='[10]'),
        txt(614, 174, 250, 250, state_text, size=16, color=INK, bold=True,
            align='left', line='multiple:1.1', ids='[10]'),
        hline(584, 432, 312),
        txt(584, 446, 312, 46, '质检可返工；仅待审核、待支付可取消。', size=16, color=MUTED, ids='[10]')
    ])
    return make_slide(9, '06 门店端功能', '订单状态机约束加工、质检与取镜的流转顺序', body, [
        ('订单页集中展示订单号、会员、门店、状态、金额、处方和创建时间。', '[8][15]'),
        ('订单主流程依次经过审核、支付、加工、质检、取镜，状态流转由枚举状态机统一约束。', '[10]'),
        ('质检或包装阶段可以返回加工中，便于处理返工场景。', '[10]'),
        ('只有待审核和待支付允许取消；加工过程另由工序节点记录操作人与完成时间。', '[10][11]')
    ], '[10]')


def page10():
    body = ''.join([
        img(TOKENS['admin_home'], 64, 128, 400, 250),
        img(TOKENS['admin_report'], 496, 128, 400, 250),
        caption(64, 386, 400, '图 8｜总部运营概览，界面数据为演示数据', '[9]'),
        caption(496, 386, 400, '图 9｜总部营收报表，界面数据为演示数据', '[9]'),
        txt(64, 430, 832, 44, '同一管理端整合门店、会员、营收与权限治理，并保留运营和平台视角边界。',
            size=18, color=INDIGO, bold=True, align='center', ids='[9][21]')
    ])
    return make_slide(10, '07 总部端功能', '总部围绕经营指标与门店对比查看运营情况', body, [
        ('总部端为连锁运营提供统一视图，当前路由覆盖概览、门店、会员和营收报表等功能。', '[9]'),
        ('左图展示经营指标、趋势、门店对比和品类构成，右图进一步展开营收报表。', '[9]'),
        ('图中的金额、订单和门店数据都属于演示数据，不能作为真实经营业绩解读。', None),
        ('总部管理端还区分运营与平台视角，路由和后端接口共同限制访问边界。', '[21]')
    ], '[9]')


def page11():
    parts = [
        node(60, 140, 140, 62, '会员', ids='[12][13]', size=18),
        node(60, 264, 140, 62, '门店', ids='[12][14]', size=18),
        node(60, 396, 140, 62, '商品 SKU', ids='[12][16]', size=18),
        node(270, 140, 150, 62, '预约', ids='[13]', size=18),
        node(270, 264, 150, 62, '验光记录', ids='[14]', size=18),
        node(270, 396, 150, 62, '门店库存', ids='[16]', size=18),
        node(520, 202, 160, 68, '订单', ids='[15]', fill='#E7F0EA', size=19),
        node(520, 330, 160, 68, '加工单 / 工序', ids='[11]', size=18),
        arrow(200, 171, 270, 171), arrow(200, 295, 270, 295),
        arrow(420, 295, 520, 247), arrow(600, 270, 600, 330),
        arrow(200, 427, 270, 427),
        txt(205, 142, 62, 22, 'memberId', size=14, color=MUTED, line='multiple:1.5'),
        txt(204, 266, 62, 22, 'storeId', size=14, color=MUTED, line='multiple:1.5'),
        txt(432, 242, 86, 22, 'prescriptionId', size=14, color=MUTED, line='multiple:1.5'),
        txt(610, 292, 70, 22, 'orderNo', size=14, color=MUTED, line='multiple:1.5'),
        txt(205, 398, 62, 22, 'skuId', size=14, color=MUTED, line='multiple:1.5'),
        txt(730, 138, 166, 32, '关键设计约束', size=20, color=INDIGO, bold=True),
        txt(730, 184, 166, 78, '订单绑定处方后不可更换，同时记录会员与经办人。', size=16, color=MUTED, ids='[15]', line='multiple:1.5'),
        hline(730, 272, 166),
        txt(730, 290, 166, 76, '验光更正生成版本关系，原始记录不被覆盖。', size=16, color=MUTED, ids='[14]', line='multiple:1.5'),
        hline(730, 376, 166),
        txt(730, 394, 166, 80, '库存可用量等于在库量减锁定量，并保留乐观锁版本。', size=16, color=MUTED, ids='[16]', line='multiple:1.5')
    ]
    return make_slide(11, '08 数据设计', '核心实体围绕会员、门店与订单建立关联', ''.join(parts), [
        ('数据设计以会员、门店、预约、验光记录、订单和库存等核心对象为基础。', '[12]'),
        ('预约关联会员、门店、验光师和号源，订单则关联会员、经办人、处方与门店。', '[13][15]'),
        ('验光记录通过更正关系保留历史，库存通过在库量与锁定量计算可用量。', '[14][16]'),
        ('加工单和工序节点继续承接订单后续流程，使业务数据能够沿主线延伸。', '[11]')
    ], '[12][13][14][15]')


def page12():
    parts = [
        node(58, 136, 178, 72, '登录认证', ids='[20]', size=19),
        node(282, 136, 178, 72, '角色与菜单', ids='[21]', size=19),
        node(506, 136, 178, 72, '接口鉴权', ids='[21]', size=19),
        node(730, 136, 178, 72, '字段披露', ids='[18]', fill='#E7F0EA', size=19),
        arrow(236, 172, 282, 172), arrow(460, 172, 506, 172), arrow(684, 172, 730, 172),
        txt(58, 220, 178, 76, 'BCrypt 校验；连续失败 5 次锁定 15 分钟。', size=16, color=MUTED, align='center', ids='[20]', line='multiple:1.5'),
        txt(282, 220, 178, 76, '按角色、视角和菜单限制前端入口。', size=16, color=MUTED, align='center', ids='[21]', line='multiple:1.5'),
        txt(506, 220, 178, 76, 'RequireRole 与实时权限在后端再次校验。', size=16, color=MUTED, align='center', ids='[20][21]', line='multiple:1.5'),
        txt(730, 220, 178, 76, 'FULL、MASKED、HIDDEN 三级最小披露。', size=16, color=MUTED, align='center', ids='[18]', line='multiple:1.5'),
        hline(64, 308, 832),
        txt(64, 326, 300, 30, '敏感访问审批链', size=20, color=INDIGO, bold=True),
        node(120, 376, 190, 66, '系统管理员申请', ids='[19]', size=17),
        node(386, 376, 190, 66, '店长审批 / 拒绝', ids='[19]', size=17),
        node(652, 376, 190, 66, '授权可撤销', ids='[19]', size=17),
        arrow(310, 409, 386, 409), arrow(576, 409, 652, 409),
        txt(64, 460, 832, 28, '同时禁止修改自己所在岗位的披露策略，防止自我提权。', size=17, color=MUTED, align='center', ids='[18]')
    ]
    return make_slide(12, '09 权限与隐私', '权限控制同时覆盖入口、接口与敏感字段', ''.join(parts), [
        ('权限设计不只控制页面是否可见，还覆盖登录认证、接口鉴权和敏感字段披露。', '[18][20][21]'),
        ('登录支持 BCrypt 校验和失败锁定，前端按角色与菜单限制入口，后端通过 RequireRole 再校验。', '[20][21]'),
        ('验光字段分 FULL、MASKED、HIDDEN 三级，无角色默认隐藏，并禁止修改自身岗位策略。', '[18]'),
        ('需要额外敏感访问时，由系统管理员申请、店长审批或拒绝，后续也可撤销。', '[19]')
    ], '[18][20][21]')


def page13():
    rows = [
        ['高风险规则', '当前判定口径'],
        ['高度近视', '任一眼等效球镜不高于 -6.00D'],
        ['高散光', '任一眼柱镜绝对值达到 2.00D'],
        ['屈光参差', '双眼等效球镜差达到 2.00D']
    ]
    body = ''.join([
        table(64, 138, 474, 218, rows, [170, 304], ids='[17]', font_size=16),
        txt(64, 382, 474, 74, '老视 / 渐进多焦点作为验配提示单独记录，不直接触发高风险复核。',
            size=18, color=INDIGO, bold=True, ids='[17]'),
        node(606, 128, 170, 58, '提交验光单', ids='[14]', size=17),
        arrow(691, 186, 691, 216),
        node(606, 216, 170, 58, '规则评估', ids='[17]', size=17),
        arrow(691, 274, 691, 300),
        rect(616, 300, 150, 88, fill='#E7F0EA', shape='diamond'),
        txt(632, 318, 118, 52, '命中高风险？', size=16, bold=True, align='center', valign='middle', line='multiple:1.5', ids='[17]'),
        arrow(691, 388, 691, 420),
        node(606, 420, 170, 58, '店长复核', ids='[17]', size=17),
        arrow(766, 344, 794, 344),
        node(794, 314, 102, 60, '无需复核', ids='[17]', size=15),
        txt(770, 392, 30, 22, '否', size=14, color=MUTED),
        txt(700, 392, 30, 22, '是', size=14, color=MUTED)
    ])
    return make_slide(13, '10 核心设计', '三类高风险规则触发店长复核，验配提示单独保留', body, [
        ('处方质控设置高度近视、高散光和屈光参差三类高风险规则。', '[17]'),
        ('高度近视和屈光参差统一使用等效球镜判断，高散光使用柱镜绝对值，避免只看球镜或符号造成漏判。', '[17]'),
        ('命中任一规则后，验光单进入店长复核；常规处方则无需复核。', '[17]'),
        ('老视和渐进多焦点属于验配复杂度提示，与患者风险分开处理，避免日常处方淹没复核队列。', '[17]')
    ], '[17]')


def page14():
    rows = [
        ['验证层级', '本轮范围', '结果'],
        ['后端单元测试', 'user / store / trade / agent', '55 项通过，0 失败、0 错误'],
        ['前端生产构建', 'customer / console / admin', '三端均构建成功'],
        ['本地服务运行', '网关 + 五个业务服务 + 三端', '全部完成启动'],
        ['页面自动访问', '13 个核心页面', '完成截图，脚本错误记录为 0']
    ]
    body = ''.join([
        txt(76, 128, 210, 60, '55', size=48, color=INDIGO, bold=True, align='center', line='multiple:1.5', ids='[23]'),
        txt(76, 190, 210, 56, ['后端单元测试', '全部通过'], size=17, color=MUTED, align='center', ids='[23]', line='multiple:1.5'),
        txt(376, 128, 210, 60, '3', size=48, color=INDIGO, bold=True, align='center', line='multiple:1.5', ids='[24]'),
        txt(376, 190, 210, 56, ['前端应用', '构建成功'], size=17, color=MUTED, align='center', ids='[24]', line='multiple:1.5'),
        txt(676, 128, 210, 60, '13', size=48, color=INDIGO, bold=True, align='center', line='multiple:1.5', ids='[26]'),
        txt(676, 190, 210, 56, ['核心页面截图', '错误记录为 0'], size=17, color=MUTED, align='center', ids='[26]', line='multiple:1.5'),
        vline(316, 140, 98, color=LINE), vline(616, 140, 98, color=LINE),
        table(64, 266, 832, 176, rows, [180, 330, 322], ids='[23][24][25][26]', font_size=15),
        txt(64, 458, 832, 34, '边界：页面访问不等于完整业务、性能或安全测试；构建仍有部分大包提示。',
            size=16, color=MUTED, align='center', ids='[24][26]')
    ])
    return make_slide(14, '11 运行验证', '当前版本通过单元测试、前端构建与运行页面验证', body, [
        ('本轮后端共执行 55 项单元测试，失败、错误和跳过均为 0。', '[23]'),
        ('顾客端、门店端和总部端均完成 Vite 生产构建，但构建输出仍提示部分 chunk 较大。', '[24]'),
        ('本地网关、五个业务服务和三个前端均完成启动，随后自动访问并截取 13 个核心页面。', '[25][26]'),
        ('这些结果证明当前版本具备运行基础，但页面访问不能替代完整业务、性能和安全测试。', '[26]')
    ], '[23][24][26]')


def page15():
    body = ''.join([
        txt(64, 126, 64, 42, '01', size=28, color=GREEN, bold=True),
        txt(132, 124, 390, 34, '三端协同', size=23, color=INDIGO, bold=True),
        txt(132, 166, 390, 64, '顾客、门店与总部围绕同一验光配镜链路协作。', size=18, color=MUTED, ids='[28]', line='multiple:1.5'),
        hline(64, 246, 458),
        txt(64, 266, 64, 42, '02', size=28, color=GREEN, bold=True),
        txt(132, 264, 390, 34, '专业约束', size=23, color=INDIGO, bold=True),
        txt(132, 306, 390, 64, '订单状态机、处方质控与字段披露共同规范业务流程。', size=18, color=MUTED, ids='[10][17][18]', line='multiple:1.5'),
        hline(64, 386, 458),
        txt(64, 406, 64, 42, '03', size=28, color=GREEN, bold=True),
        txt(132, 404, 390, 34, '运行验证', size=23, color=INDIGO, bold=True),
        txt(132, 446, 390, 56, '55 项测试通过与三端构建为当前版本提供验证支撑。', size=17, color=MUTED, ids='[23][24]', line='multiple:1.5'),
        vline(584, 142, 296, color=LINE),
        txt(610, 168, 286, 96, 'Q&A', size=64, color=INDIGO, bold=True, align='center', line='multiple:1.5'),
        txt(610, 284, 286, 42, '恳请各位老师批评指正', size=21, color=GREEN, bold=True, align='center'),
        txt(610, 350, 286, 34, '谢谢聆听', size=19, color=MUTED, align='center')
    ])
    return make_slide(15, '12 总结与答辩', '围绕真实业务流程形成可运行的系统实现', body, [
        ('本项目围绕验光配镜业务，将顾客、门店和总部三类角色连接到同一条流程主线。', '[28]'),
        ('核心设计包括订单状态机、处方高风险质控，以及覆盖入口、接口和字段的权限控制。', '[10][17][18][21]'),
        ('当前版本已通过 55 项后端单元测试和三端生产构建，并完成真实页面运行验证。', '[23][24][26]'),
        ('我的汇报到这里，恳请各位老师批评指正。', None)
    ], '[23][28]')


PAGES = [page01, page02, page03, page04, page05, page06, page07, page08, page09, page10, page11, page12, page13, page14, page15]

if __name__ == '__main__':
    number = int(sys.argv[1])
    xml = PAGES[number - 1]()
    target = OUT / f'page-{number:02d}-v01.xml'
    target.write_text(xml, encoding='utf-8')
    print(target)
