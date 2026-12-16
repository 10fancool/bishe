/**
 * 三端按钮盘点（只读）
 *
 * 扫描 frontend-v2/apps 下所有 .vue，提取：
 *   - 每个带 @click 的元素：标签、按钮文案、type、:loading / :disabled、点击表达式
 *   - 表达式对应的处理函数体，以及函数体里调用的 api.xxx.yyy()
 *
 * 输出：docs/button-audit/inventory.md + inventory.json
 * 用法：node deploy/verify/button-scan.js
 */
const fs = require('fs')
const path = require('path')

const ROOT = path.join(__dirname, '..', '..')
const APPS_DIR = path.join(ROOT, 'frontend-v2', 'apps')
const API_FILE = path.join(ROOT, 'frontend-v2', 'packages', 'api', 'src', 'index.js')
const OUT_DIR = path.join(ROOT, 'docs', 'button-audit')

function walk(dir, out = []) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === 'node_modules' || entry.name === 'dist') continue
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) walk(full, out)
    else if (entry.name.endsWith('.vue')) out.push(full)
  }
  return out
}

/** 从 packages/api/src/index.js 提取已定义的方法名：{ group: Set(method) } */
function collectApiMethods() {
  const src = fs.readFileSync(API_FILE, 'utf8')
  const groups = {}
  const re = /export function (\w+)Api\(http\)\s*\{([\s\S]*?)\n\}/g
  let m
  while ((m = re.exec(src))) {
    const [, name, body] = m
    const methods = new Set()
    const mm = /(\w+):\s*\(?[\w\s,{}]*\)?\s*=>|(\w+):\s*function/g
    let x
    while ((x = mm.exec(body))) methods.add(x[1] || x[2])
    groups[name] = methods
  }

  // createApi() 里会把 xxxApi 挂成别名（如 product: productAdminApi(http)），
  // 扫描时按别名建一份，避免把 product.toggle 误报成"未定义接口"。
  const createBlock = src.slice(src.indexOf('export function createApi'))
  const aliasRe = /(\w+):\s*(\w+)Api\(http\)/g
  let a
  while ((a = aliasRe.exec(createBlock))) {
    const [, alias, factory] = a
    if (groups[factory]) groups[alias] = groups[factory]
  }
  return groups
}

/** 提取 <template> 内带 @click 的标签 */
function extractClickables(template) {
  const items = []
  const tagRe = /<([A-Za-z][\w-]*)([\s\S]*?)\/?>/g
  let m
  while ((m = tagRe.exec(template))) {
    const [raw, tag, attrs] = m
    if (!/@click|v-on:click/.test(attrs)) continue
    const clickMatch = attrs.match(/@click(?:\.\w+)*\s*=\s*"([^"]*)"/) || attrs.match(/v-on:click="([^"]*)"/)
    const expr = clickMatch ? clickMatch[1] : ''
    const type = (attrs.match(/(?:^|\s)type="([^"]*)"/) || [])[1] || ''
    const loading = /:loading/.test(attrs)
    const disabled = /:disabled|disabled=/.test(attrs)
    const plain = /(?:^|\s)plain(?:\s|$)/.test(attrs) || /:plain/.test(attrs)
    const link = /(?:^|\s)link(?:\s|$)/.test(attrs)
    // 文案：自闭合标签后面没有文案；否则取到下一个 '<' 之前
    let label = ''
    if (!/\/>$/.test(raw.trim())) {
      const after = template.slice(tagRe.lastIndex)
      const close = after.indexOf('<')
      label = (close >= 0 ? after.slice(0, close) : after).replace(/\{\{|\}\}/g, '').replace(/\s+/g, ' ').trim()
    }
    if (!label) {
      const titleMatch = attrs.match(/(?:title|aria-label)="([^"]*)"/)
      label = titleMatch ? titleMatch[1] : ''
    }
    items.push({ tag, label, type, loading, disabled, plain, link, expr, raw: raw.replace(/\s+/g, ' ').slice(0, 200) })
  }
  return items
}

/** 提取脚本里的函数体（支持 function 声明与 const 箭头函数） */
function extractFunctions(script) {
  const fns = {}
  // function name(args) { ... }
  const fnRe = /function\s+(\w+)\s*\([^)]*\)\s*\{/g
  let m
  while ((m = fnRe.exec(script))) {
    const name = m[1]
    const start = fnRe.lastIndex - 1
    fns[name] = readBlock(script, start)
  }
  // const name = async (args) => { ... }
  const arrowRe = /const\s+(\w+)\s*=\s*(?:async\s*)?(?:\([^)]*\)|\w+)\s*=>\s*\{/g
  while ((m = arrowRe.exec(script))) {
    const name = m[1]
    const start = arrowRe.lastIndex - 1
    fns[name] = readBlock(script, start)
  }
  return fns
}

function readBlock(src, openBraceIndex) {
  let depth = 0
  for (let i = openBraceIndex; i < src.length; i += 1) {
    const ch = src[i]
    if (ch === '{') depth += 1
    else if (ch === '}') {
      depth -= 1
      if (depth === 0) return src.slice(openBraceIndex + 1, i)
    }
  }
  return src.slice(openBraceIndex + 1, src.length)
}

function apisIn(body) {
  const found = []
  const re = /api\.(\w+)\.(\w+)\s*\(/g
  let m
  while ((m = re.exec(body))) found.push(`${m[1]}.${m[2]}`)
  return [...new Set(found)]
}

function guardsIn(body) {
  const tags = []
  if (/ElMessageBox\.(confirm|alert)/.test(body)) tags.push('二次确认')
  if (/ElMessage\.(success|error|warning|info)/.test(body)) tags.push('消息反馈')
  if (/router\.(push|replace)/.test(body)) tags.push('页面跳转')
  if (/loading/i.test(body)) tags.push('loading')
  return tags
}

function handlerNames(expr) {
  const names = []
  const re = /(?:^|[^.\w])([A-Za-z_$][\w$]*)\s*\(/g
  let m
  while ((m = re.exec(expr))) names.push(m[1])
  return names.filter((n) => !['if', 'for', 'return', 'Number', 'String'].includes(n))
}

function main() {
  const apiGroups = collectApiMethods()
  const definedApi = new Set()
  for (const [g, set] of Object.entries(apiGroups)) for (const m of set) definedApi.add(`${g}.${m}`)

  const files = walk(APPS_DIR).sort()
  const inventory = []
  const missingApis = new Map()

  for (const file of files) {
    const src = fs.readFileSync(file, 'utf8')
    const tStart = src.indexOf('<template>')
    const tEnd = src.lastIndexOf('</template>')
    if (tStart < 0 || tEnd < 0) continue
    const template = src.slice(tStart, tEnd)
    const sStart = src.indexOf('<script')
    const sEnd = src.lastIndexOf('</script>')
    const script = sStart >= 0 ? src.slice(sStart, sEnd) : ''
    const fns = extractFunctions(script)

    const rel = path.relative(ROOT, file).replace(/\\/g, '/')
    const app = rel.split('/')[2]
    const items = extractClickables(template)
    for (const item of items) {
      const names = handlerNames(item.expr)
      const calledApis = []
      const guards = new Set()
      for (const n of names) {
        const body = fns[n]
        if (!body) continue
        apisIn(body).forEach((a) => calledApis.push(a))
        guardsIn(body).forEach((g) => guards.add(g))
      }
      for (const a of calledApis) {
        if (!definedApi.has(a)) missingApis.set(a, (missingApis.get(a) || 0) + 1)
      }
      inventory.push({
        app,
        file: rel.replace(/^frontend-v2\/apps\//, ''),
        tag: item.tag,
        label: item.label,
        type: item.type,
        loading: item.loading,
        disabled: item.disabled,
        plain: item.plain,
        link: item.link,
        expr: item.expr,
        apis: [...new Set(calledApis)],
        guards: [...guards]
      })
    }
  }

  fs.mkdirSync(OUT_DIR, { recursive: true })
  fs.writeFileSync(path.join(OUT_DIR, 'inventory.json'), JSON.stringify(inventory, null, 2), 'utf8')

  const byApp = {}
  for (const it of inventory) (byApp[it.app] = byApp[it.app] || []).push(it)

  let md = '# 三端按钮盘点（自动生成）\n\n'
  md += `> 扫描时间：${new Date().toISOString()}\n`
  md += `> 文件数：${files.length}；可点击元素：${inventory.length}\n\n`
  for (const [app, items] of Object.entries(byApp)) {
    md += `## ${app}（${items.length}）\n\n`
    md += '| 页面 | 元素 | 文案 | type | loading | disabled | 点击表达式 | 调用接口 | 护栏 |\n'
    md += '|---|---|---|---|---|---|---|---|---|\n'
    for (const it of items) {
      md += `| ${it.file.split('/').pop()} | ${it.tag} | ${(it.label || '').replace(/\|/g, '\\|')} | ${it.type || ''} | ${it.loading ? 'Y' : ''} | ${it.disabled ? 'Y' : ''} | \`${(it.expr || '').replace(/\|/g, '\\|')}\` | ${it.apis.join('<br>')} | ${it.guards.join('/')} |\n`
    }
    md += '\n'
  }

  md += '## 未在 packages/api 定义的接口调用\n\n'
  if (missingApis.size === 0) md += '无。\n'
  else for (const [a, n] of missingApis) md += `- \`${a}\`（被引用 ${n} 次）\n`

  fs.writeFileSync(path.join(OUT_DIR, 'inventory.md'), md, 'utf8')
  console.log(`可点击元素 ${inventory.length} 个，写入 ${path.relative(ROOT, OUT_DIR)}/inventory.md`)
  for (const [app, items] of Object.entries(byApp)) console.log(`  ${app}: ${items.length}`)
  if (missingApis.size) console.log('未定义接口:', [...missingApis.keys()].join(', '))
}

main()
