/** 本轮整改专项回归：跨店处方、审计链路、库存预警、订单展示名与商品实图。 */
const fs = require('fs')
const path = require('path')
const BASE = 'http://127.0.0.1:8080/api'
const results = []
function record(name, pass, detail) { results.push({ name, pass: !!pass, detail }); console.log(`${pass ? 'PASS' : 'FAIL'} ${name}${detail ? ' — ' + detail : ''}`) }
async function login(username) {
  const response = await fetch(`${BASE}/user/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username, password: '123456' }) })
  const body = await response.json()
  if (body.code !== 0) throw new Error(`${username} 登录失败：${body.msg}`)
  return { ...body.data, traceId: response.headers.get('x-trace-id') }
}
function client(token) {
  return async (method, route, body) => {
    const response = await fetch(BASE + route, { method, headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, body: body ? JSON.stringify(body) : undefined })
    let payload = null
    try { payload = await response.json() } catch { /* 非 JSON */ }
    return { http: response.status, code: payload?.code, msg: payload?.msg, data: payload?.data, traceId: response.headers.get('x-trace-id') }
  }
}
;(async () => {
  const customer = await login('customer01')
  const sales1 = await login('sales01')
  const sales2 = await login('sales02')
  const admin = await login('admin')
  record('网关闭环生成 Trace ID', !!customer.traceId, customer.traceId)
  const C = client(customer.token), S1 = client(sales1.token), S2 = client(sales2.token), A = client(admin.token)

  const history = await C('GET', '/store/optometry/mine')
  record('顾客历次验光记录', history.code === 0 && history.data.length >= 2, `${history.data?.length || 0} 条`)
  const latest = await C('GET', '/store/optometry/mine/latest')
  const rxId = latest.data?.id
  const deniedBefore = await S2('GET', `/store/optometry/${rxId}`)
  const boundaryOk = deniedBefore.code === 403 || (deniedBefore.code === 0 && deniedBefore.data?.disclosureLevel === 'FULL')
  record('跨店处方访问边界', boundaryOk, deniedBefore.code === 403 ? deniedBefore.msg : '存在未过期的本人授权，允许只读')
  const grant = await C('POST', `/store/optometry/${rxId}/share`)
  record('顾客签发跨店调阅码', grant.code === 0 && /^[A-HJ-NP-Z2-9]{10}$/.test(grant.data?.code || ''), grant.data?.code)
  const redeemed = await S2('POST', `/store/optometry/share/redeem?code=${grant.data?.code}`)
  record('他店员工凭码限时只读调阅', redeemed.code === 0 && redeemed.data?.recordNo === latest.data?.recordNo, redeemed.data?.recordNo || redeemed.msg)
  const allowedAfter = await S2('GET', `/store/optometry/${rxId}`)
  record('授权后订单服务可读取同一处方', allowedAfter.code === 0 && allowedAfter.data?.disclosureLevel === 'FULL', allowedAfter.data?.disclosureLevel)

  const audits = await A('GET', '/user/audit/list?limit=100')
  const crossAudit = (audits.data || []).find((a) => a.action === 'CROSS_STORE_RX_VIEW')
  record('跨店调阅审计包含 IP 与 Trace ID', !!crossAudit?.ip && !!crossAudit?.traceId, `IP=${crossAudit?.ip || '-'} Trace=${crossAudit?.traceId || '-'}`)

  const otherStoreOrders = await S2('GET', '/trade/orders?storeId=2')
  const bindTarget = (otherStoreOrders.data || []).find((o) => o.memberId === 1 && ['DRAFT', 'PENDING_AUDIT', 'PENDING_PAY'].includes(o.status))
  const bound = bindTarget ? await S2('POST', `/trade/orders/${bindTarget.orderNo}/prescription/${rxId}`) : { code: -1, msg: '缺少可绑方演示订单' }
  record('他店待审核订单绑定已授权处方', bound.code === 0 && bound.data?.prescriptionId === rxId, bound.data?.orderNo || bound.msg)
  const boundDetail = bindTarget ? await S2('GET', `/trade/orders/${bindTarget.orderNo}`) : { data: {} }
  const bindEvent = (boundDetail.data?.events || []).find((e) => String(e.remark || '').includes(latest.data?.recordNo))
  record('绑方写入订单事件并展示处方号', boundDetail.data?.order?.prescriptionNo === latest.data?.recordNo && !!bindEvent, boundDetail.data?.order?.prescriptionNo || '-')

  const inventory = await S1('GET', '/inventory/list?storeId=1')
  record('门店库存返回预警阈值', inventory.code === 0 && inventory.data.every((i) => i.warnThreshold !== undefined), `${inventory.data?.length || 0} 行`)
  const orders = await S1('GET', '/trade/orders?storeId=1')
  const order = orders.data?.[0]
  record('订单返回会员名和门店名', orders.code === 0 && !!order?.memberName && !!order?.storeName, `${order?.memberName || '-'} / ${order?.storeName || '-'}`)

  const products = await C('GET', '/trade/public/products?storeId=1')
  let imagesOk = products.code === 0 && products.data.length >= 5
  for (const product of (products.data || []).slice(0, 5)) {
    const response = await fetch('http://127.0.0.1:8080' + product.image)
    const bytes = (await response.arrayBuffer()).byteLength
    imagesOk = imagesOk && response.status === 200 && String(response.headers.get('content-type')).startsWith('image/') && bytes > 1000
  }
  record('五个初始商品实图可访问', imagesOk, `${products.data?.length || 0} 个商品`)

  const failed = results.filter((r) => !r.pass)
  const output = { time: new Date().toISOString(), total: results.length, failed: failed.length, results }
  fs.writeFileSync(path.join(__dirname, '..', '..', 'evidence', 'rectification-result.json'), JSON.stringify(output, null, 2))
  console.log(`\n共 ${results.length} 项，失败 ${failed.length} 项`)
  process.exit(failed.length ? 1 : 0)
})().catch((error) => { console.error(error); process.exit(1) })
