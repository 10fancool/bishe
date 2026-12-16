/**
 * 验证张敏（manager01，门店 1）只能看到本店数据。
 */
const fs = require('fs')
const path = require('path')

const BASE = 'http://127.0.0.1:8080/api'
const OUT = path.join(__dirname, '..', '..', 'evidence', 'manager-scope-result.json')

async function login() {
  const response = await fetch(BASE + '/user/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'manager01', password: '123456' })
  }).then((item) => item.json())
  return response.data
}

async function api(token, method, url) {
  const response = await fetch(BASE + url, {
    method,
    headers: { Authorization: 'Bearer ' + token }
  })
  return response.json()
}

function unique(values) {
  return [...new Set(values.filter((value) => value != null))]
}

async function main() {
  const profile = await login()
  const token = profile.token
  const [stores, inventory, orders, appointments, report, audit] = await Promise.all([
    api(token, 'GET', '/store/list'),
    api(token, 'GET', '/inventory/list'),
    api(token, 'GET', '/trade/orders'),
    api(token, 'GET', '/store/appointments'),
    api(token, 'GET', '/trade/report/summary'),
    api(token, 'GET', '/user/audit/list')
  ])
  const ownStatus = await api(token, 'POST', '/store/1/status?value=1')
  const otherStatus = await api(token, 'POST', '/store/2/status?value=1')

  const result = {
    account: 'manager01',
    expectedStoreId: 1,
    counts: {
      stores: (stores.data || []).length,
      inventoryRows: (inventory.data || []).length,
      orders: (orders.data || []).length,
      appointments: (appointments.data || []).length,
      reportStores: (report.data?.stores || []).length
    },
    checks: [
      { name: '门店列表仅本店', values: unique((stores.data || []).map((item) => item.id)) },
      { name: '库存仅本店', values: unique((inventory.data || []).map((item) => item.storeId)) },
      { name: '订单仅本店', values: unique((orders.data || []).map((item) => item.storeId)) },
      { name: '预约仅本店', values: unique((appointments.data || []).map((item) => item.storeId)) },
      {
        name: '报表仅本店',
        values: unique((report.data?.stores || []).map((item) => item.storeId))
      },
      { name: '日志审计不可见', values: audit.code === 403 ? [403] : [audit.code] },
      { name: '本店营业状态可操作', values: [ownStatus.code] },
      { name: '其他门店状态不可操作', values: [otherStatus.code] }
    ]
  }

  result.pass = result.checks.every((check) =>
    check.name === '日志审计不可见' || check.name === '其他门店状态不可操作'
      ? check.values.length === 1 && check.values[0] === 403
      : check.name === '本店营业状态可操作'
        ? check.values[0] === 0
        : check.values.every((value) => value === 1)
  )

  fs.writeFileSync(OUT, JSON.stringify(result, null, 2), 'utf8')
  result.checks.forEach((check) => {
    console.log(`${check.name}: ${JSON.stringify(check.values)}`)
  })
  console.log(result.pass ? 'PASS 张敏门店数据隔离' : 'FAIL 张敏门店数据隔离')
  process.exit(result.pass ? 0 : 1)
}

main().catch((error) => {
  console.error(error)
  process.exit(1)
})
