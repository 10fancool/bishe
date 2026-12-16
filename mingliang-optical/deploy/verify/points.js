/**
 * 验证积分抵扣与支付后积分奖励。
 */
const fs = require('fs')
const path = require('path')

const BASE = 'http://127.0.0.1:8080/api'
const OUT = path.join(__dirname, '..', '..', 'evidence', 'points-result.json')

async function login(username) {
  const result = await fetch(BASE + '/user/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password: '123456' })
  }).then((response) => response.json())
  return result.data
}

async function api(token, method, url, body) {
  const response = await fetch(BASE + url, {
    method,
    headers: {
      'Content-Type': 'application/json',
      Authorization: 'Bearer ' + token
    },
    body: body ? JSON.stringify(body) : undefined
  })
  return response.json()
}

async function main() {
  const customer = await login('customer01')
  const admin = await login('admin')
  // 订单审核是独立岗位：积分用例下单人是顾客，必须由审核岗放行后才能支付
  const manager = await login('manager01')
  const memberBefore = await api(customer.token, 'GET', '/user/member/1')
  const availability = await api(customer.token, 'GET', '/inventory/availability?storeId=1')
  const sku = (availability.data || []).find((item) => item.available > 0)
  if (!sku) throw new Error('门店 1 没有可用于积分测试的库存')

  const created = await api(customer.token, 'POST', '/trade/orders', {
    storeId: 1,
    memberId: 1,
    requestId: `points-test-${Date.now()}`,
    pointsToUse: 100,
    items: [{ skuId: sku.skuId, qty: 1 }]
  })
  if (created.code !== 0) throw new Error(created.msg || '积分订单创建失败')

  const memberAfterRedeem = await api(customer.token, 'GET', '/user/member/1')
  await api(manager.token, 'POST', `/trade/orders/${created.data.orderNo}/audit?pass=true&remark=${encodeURIComponent('积分用例：审核通过')}`)
  const paid = await api(customer.token, 'POST', `/trade/orders/${created.data.orderNo}/pay`)
  if (paid.code !== 0) throw new Error(paid.msg || '积分订单支付失败')
  const memberAfterPay = await api(customer.token, 'GET', '/user/member/1')
  const earned = Math.min(2000, Math.floor(Number(created.data.totalAmount)))

  const result = {
    orderNo: created.data.orderNo,
    skuId: sku.skuId,
    pointsBefore: memberBefore.data.points,
    pointsUsed: created.data.pointsUsed,
    pointsDiscount: created.data.pointsDiscount,
    payableAmount: created.data.totalAmount,
    pointsAfterRedeem: memberAfterRedeem.data.points,
    pointsEarned: earned,
    pointsAfterPay: memberAfterPay.data.points,
    pass:
      created.data.pointsUsed === 100 &&
      Number(created.data.pointsDiscount) === 1 &&
      memberAfterRedeem.data.points === memberBefore.data.points - 100 &&
      memberAfterPay.data.points === memberAfterRedeem.data.points + earned
  }

  fs.writeFileSync(OUT, JSON.stringify(result, null, 2), 'utf8')
  console.log(JSON.stringify(result, null, 2))
  process.exit(result.pass ? 0 : 1)
}

main().catch((error) => {
  console.error(error)
  process.exit(1)
})
