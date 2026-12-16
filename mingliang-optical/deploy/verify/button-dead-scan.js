/**
 * 按钮“死链”检查（只读）
 *
 * 对 docs/button-audit/inventory.json 里的每个 @click 表达式：
 *   - 提取被调用的处理函数名
 *   - 到对应 .vue 的 <script> 里找函数是否定义（function / const / let / 对象方法）
 * 找不到即报告为可疑死按钮。
 *
 * 用法：node deploy/verify/button-dead-scan.js
 */
const fs = require('fs')
const path = require('path')

const ROOT = path.join(__dirname, '..', '..')
const APPS = path.join(ROOT, 'frontend-v2', 'apps')
const inv = JSON.parse(fs.readFileSync(path.join(ROOT, 'docs', 'button-audit', 'inventory.json'), 'utf8'))

function scriptOf(fileRel) {
  // fileRel 形如 admin/src/views/Coupons.vue
  const p = path.join(APPS, fileRel)
  return fs.readFileSync(p, 'utf8')
}

function scriptOnly(src) {
  const s = src.indexOf('<script')
  const e = src.lastIndexOf('</script>')
  return s >= 0 ? src.slice(s, e) : ''
}

/** 从 import 语句里收集本文件可见的标识符（含解构导入与默认导入） */
function importedNames(src) {
  const names = new Set()
  const re = /import\s+([\s\S]*?)\s+from\s+['"][^'"]+['"]/g
  let m
  while ((m = re.exec(src))) {
    const clause = m[1]
    // 具名导入 { a, b as c }
    const braces = clause.match(/\{([\s\S]*?)\}/)
    if (braces) {
      braces[1]
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean)
        .forEach((part) => {
          const asMatch = part.match(/\bas\s+([A-Za-z_$][\w$]*)/)
          names.add(asMatch ? asMatch[1] : part.split(/\s+/)[0])
        })
    }
    // 默认导入 import Foo from
    const def = clause.match(/^\s*([A-Za-z_$][\w$]*)\s*(?:,|$)/)
    if (def) names.add(def[1])
    // 命名空间导入 import * as ns
    const ns = clause.match(/\*\s+as\s+([A-Za-z_$][\w$]*)/)
    if (ns) names.add(ns[1])
  }
  return names
}

function isDefined(script, name) {
  const patterns = [
    new RegExp(`function\\s+${name}\\s*\\(`),
    new RegExp(`(const|let|var)\\s+${name}\\s*=`),
    new RegExp(`${name}\\s*:\\s*(async\\s*)?(function|\\()`),
    new RegExp(`(async\\s+)?${name}\\s*\\([^)]*\\)\\s*\\{`) // 对象字面量简写 / 组件方法
  ]
  return patterns.some((re) => re.test(script))
}

const cache = new Map()
const suspects = []
for (const it of inv) {
  const expr = it.expr || ''
  const names = [...expr.matchAll(/(?:^|[^.\w])([A-Za-z_$][\w$]*)\s*\(/g)]
    .map((m) => m[1])
    .filter((n) => !['if', 'for', 'return', 'Number', 'String', 'emit', 'parseInt', 'parseFloat'].includes(n))
  if (!names.length) continue
  if (!cache.has(it.file)) {
    const src = scriptOf(it.file)
    cache.set(it.file, { script: scriptOnly(src), imports: importedNames(src) })
  }
  const { script, imports } = cache.get(it.file)
  for (const n of names) {
    if (imports.has(n)) continue
    if (!isDefined(script, n)) {
      suspects.push(`${it.app}/${it.file} | ${it.label || '(无文案)'} | ${expr} | 未找到处理函数 ${n}`)
    }
  }
}

if (!suspects.length) {
  console.log('未发现「处理函数未定义」的按钮')
} else {
  console.log(`发现 ${suspects.length} 个可疑死按钮：`)
  suspects.forEach((s) => console.log('SUSPECT  ' + s))
  process.exitCode = 1
}
