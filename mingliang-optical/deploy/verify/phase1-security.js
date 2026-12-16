/**
 * Phase 1 安全与正确性验收脚本
 *
 * 覆盖本轮修复的 4 个缺口：
 *   1) 验光师档案接口鉴权 + PII 脱敏
 *   2) 会员/账号手机号脱敏，本人可看完整
 *   3) 积分流水唯一键（幂等）
 *   4) 审计记录真实操作人 / IP / traceId
 *
 * 用法：node deploy/verify/phase1-security.js
 * 前置：6 个后端服务已启动；已执行过 deploy/seed/demo.js（审计断言需要新数据）。
 * 输出：控制台 + evidence/phase1-security-result.json
 */

const fs = require('fs')
const path = require('path')
const { execSync } = require('child_process')

const BASE = process.env.API_BASE || 'http://127.0.0.1:8080/api'
const MYSQL_CANDIDATES = [
  process.env.MYSQL_BIN,
  process.env.MYSQL,
  'E:\\code\\mysql\\server\\bin\\mysql.exe',
  'C:\\Program Files\\MySQL\\MySQL Server 8.0\\bin\\mysql.exe'
].filter(Boolean)
const MYSQL = MYSQL_CANDIDATES.find((c) => !c.includes('\\') || fs.existsSync(c)) || 'mysql'
const OUT = path.join(__dirname, '..', '..', 'evidence', 'phase1-security-result.json')

const results = []

function check(name, pass, detail) {
  results.push({ name, pass, detail })
  console.log(`${pass ? 'PASS' : 'FAIL'}  ${name}${detail ? ` — ${detail}` : ''}`)
}

function sql(q) {
  return execSync(`"${MYSQL}" -uroot -proot -N -e "${q}" 2>nul`).toString().trim()
}

async function call(method, p, body, token) {
  const res = await fetch(BASE + p, {
    method,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      ...(token ? { Authorization: `Bearer ${token}` } : {})
    },
    body: body ? JSON.stringify(body) : undefined
  })
  let payload = null
  try {
    payload = await res.json()
  } catch {
    payload = null
  }
  return { status: res.status, payload, data: payload?.data, msg: payload?.msg }
}

async function login(username) {
  const r = await call('POST', '/user/login', { username, password: '123456' })
  if (!r.data?.token) throw new Error(`登录失败：${username} ${r.msg}`)
  return r.data
}

async function main() {
  const admin = await login('admin')
  const manager = await login('manager01')
  const customer = await login('customer01')

  /** 本项目约定：鉴权失败由全局异常处理器包成 HTTP 200 + body.code=403。
   *  断言同时接受 HTTP 403 与 body.code=403，避免把框架约定误判成漏洞。 */
  const denied = (r) => r.status === 403 || r.payload?.code === 403
  const denyDetail = (r) => `HTTP ${r.status} / code ${r.payload?.code ?? '-'} ${r.msg || ''}`

  // ---------- 1. 验光师档案接口鉴权 ----------
  const anon = await call('GET', '/store/optometrist/list')
  check('匿名访问验光师列表被拒绝', anon.status === 401 || anon.payload?.code === 401, denyDetail(anon))

  const asCustomer = await call('GET', '/store/optometrist/list', null, customer.token)
  check('顾客访问验光师列表被禁止', denied(asCustomer) && !asCustomer.data, denyDetail(asCustomer))

  const asManager = await call('GET', '/store/optometrist/list', null, manager.token)
  check('店长可访问验光师列表', asManager.status === 200 && Array.isArray(asManager.data), `HTTP ${asManager.status}`)

  const optos = Array.isArray(asManager.data) ? asManager.data : []
  const allMasked = optos.length > 0 && optos.every((o) => !o.phone || String(o.phone).includes('*'))
  const certMasked = optos.every((o) => !o.certNo || String(o.certNo).includes('*'))
  check('验光师手机号已脱敏', allMasked, optos.slice(0, 2).map((o) => o.phone).join(', '))
  check('验光师证件号已脱敏', certMasked, optos.slice(0, 2).map((o) => o.certNo).join(', '))

  // ---------- 2. 会员 PII 脱敏 ----------
  const members = await call('GET', '/user/member/list', null, manager.token)
  const memberList = Array.isArray(members.data) ? members.data : []
  check(
    '店长查看会员列表时手机号已脱敏',
    members.status === 200 && memberList.length > 0 && memberList.every((m) => !m.phone || String(m.phone).includes('*')),
    memberList.slice(0, 2).map((m) => m.phone).join(', ')
  )

  const customerReadMembers = await call('GET', '/user/member/list', null, customer.token)
  check('顾客不能查会员列表', denied(customerReadMembers) && !customerReadMembers.data, denyDetail(customerReadMembers))

  const self = await call('GET', `/user/member/${customer.memberId}`, null, customer.token)
  const selfPhone = self.data?.phone
  check(
    '顾客可查看本人完整手机号',
    self.status === 200 && Boolean(selfPhone) && !String(selfPhone).includes('*'),
    String(selfPhone)
  )

  // ---------- 3. 积分幂等唯一键 ----------
  let idx = ''
  try {
    idx = sql(
      "select index_name from information_schema.statistics where table_schema='ml_user' and table_name='point_log' and non_unique=0 and index_name<>'PRIMARY' limit 1"
    )
  } catch (e) {
    idx = ''
  }
  check('point_log 存在业务唯一索引', Boolean(idx), idx || '未找到')

  let dup = '0'
  try {
    dup = sql(
      'select count(*) from (select member_id,biz_no from ml_user.point_log where biz_no is not null group by member_id,biz_no having count(*)>1) t'
    )
  } catch (e) {
    dup = 'ERR'
  }
  check('point_log 无重复业务号', dup === '0', `重复组=${dup}`)

  // ---------- 4. 审计真实操作人 / IP / traceId ----------
  const audits = await call('GET', '/user/audit/list?action=ORDER_CREATE&limit=5', null, admin.token)
  const rows = Array.isArray(audits.data) ? audits.data : []
  const latest = rows[0]
  check(
    '审计记录包含真实操作人',
    Boolean(latest) && latest.username && latest.username !== 'system',
    latest ? `username=${latest.username}` : '无 ORDER_CREATE 记录（先运行 demo.js）'
  )
  check('审计记录包含请求 IP', Boolean(latest && latest.ip), latest?.ip || '空')
  check('审计记录包含 traceId', Boolean(latest && latest.traceId), latest?.traceId || '空')

  // ---------- 汇总 ----------
  const failed = results.filter((r) => !r.pass)
  const report = {
    time: new Date().toISOString(),
    base: BASE,
    total: results.length,
    passed: results.length - failed.length,
    failed: failed.length,
    results
  }
  fs.mkdirSync(path.dirname(OUT), { recursive: true })
  fs.writeFileSync(OUT, JSON.stringify(report, null, 2), 'utf8')
  console.log(`\n${report.passed}/${report.total} 通过，结果写入 ${OUT}`)
  if (failed.length) process.exitCode = 1
}

main().catch((e) => {
  console.error('脚本中断：', e.message)
  process.exitCode = 1
})
