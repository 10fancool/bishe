/**
 * 演示场景补齐：在已启动的本机环境生成
 *   - 未来 14 天号源
 *   - 可用优惠券
 *   - 库存不足商品
 *   - 待审批退款
 *   - 最近 30 天经营数据与待处理加工任务
 * 需要本机 mysql 客户端用于回填历史时间；MYSQL_PASSWORD 默认 root。
 * 用法：node deploy/seed/scenario.js
 */
const fs = require('fs')
const { execFileSync } = require('child_process')

const BASE = process.env.API_BASE || 'http://127.0.0.1:8080/api'
const MYSQL_EXE = process.env.MYSQL_EXE || 'E:\\code\\mysql\\server\\bin\\mysql.exe'
const MYSQL_USER = process.env.MYSQL_USER || 'root'
const MYSQL_PASSWORD = process.env.MYSQL_PASSWORD || 'root'
const MYSQL_HOST = process.env.MYSQL_HOST || '127.0.0.1'
const MYSQL_PORT = process.env.MYSQL_PORT || '3306'

function localDate(d) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}
const TODAY = process.env.DEMO_DATE || localDate(new Date())
const dateAdd = (days) => {
  const d = new Date(`${TODAY}T00:00:00`)
  d.setDate(d.getDate() + days)
  return localDate(d)
}

async function req(method, path, body, token = '') {
  const response = await fetch(BASE + path, {
    method,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      ...(token ? { Authorization: 'Bearer ' + token } : {})
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const payload = await response.json()
  if (!response.ok || payload.code !== 0) {
    throw new Error(`${method} ${path}: ${payload?.msg || response.status}`)
  }
  return payload.data
}

async function tryReq(method, path, body, token) {
  try {
    return await req(method, path, body, token)
  } catch (error) {
    if (/已|重复|存在|不允许|状态|不能|未审核|待支付|已收录/.test(error.message)) return null
    throw error
  }
}

const login = (username, password = '123456') =>
  req('POST', '/user/login', { username, password })

function sql(statement) {
  if (!fs.existsSync(MYSQL_EXE)) return false
  execFileSync(MYSQL_EXE, [
    '--no-defaults', '--protocol=tcp', `--host=${MYSQL_HOST}`, `--port=${MYSQL_PORT}`,
    `--user=${MYSQL_USER}`, `--password=${MYSQL_PASSWORD}`, '--default-character-set=utf8mb4',
    '--execute=' + statement
  ], { encoding: 'utf8', stdio: 'pipe' })
  return true
}

async function main() {
  const hq = await login('hqAdmin01')
  const manager = await login('manager01')
  const customer = await login('customer01')
  const store = Number(manager.storeId || 1)
  const member = Number(customer.memberId)
  if (!member) throw new Error('customer01 未绑定会员档案')

  // 1. 未来 14 天号源
  const optometrists = await req('GET', `/store/${store}/optometrists`, undefined, manager.token)
  for (const optometrist of (optometrists || []).slice(0, 2)) {
    await tryReq('POST', '/store/slots/batch', {
      storeId: store,
      optometristId: optometrist.id,
      dateFrom: dateAdd(1),
      dateTo: dateAdd(14),
      templates: [
        { startTime: '09:00', endTime: '09:30', capacity: 2 },
        { startTime: '14:00', endTime: '14:30', capacity: 2 }
      ]
    }, manager.token)
  }
  console.log('OK 未来 14 天号源')

  // 2. 可用优惠券
  const templates = await req('GET', '/trade/coupons/templates?page=1&size=100', undefined, hq.token)
  const templateList = Array.isArray(templates) ? templates : templates?.list || []
  let coupon = templateList.find((item) => item.name === '演示体验券' && item.status !== 0)
  if (!coupon) {
    coupon = await req('POST', '/trade/coupons/templates', {
      name: '演示体验券', type: 'FIXED', thresholdAmount: 1, discountValue: 10,
      totalCount: 100, perMemberLimit: 1,
      validFrom: `${TODAY} 00:00:00`, validTo: `${dateAdd(14)} 23:59:59`
    }, hq.token)
  }
  await tryReq('POST', `/trade/coupons/claim?memberId=${member}&templateId=${coupon.id}`, undefined, customer.token)
  console.log('OK 可用优惠券')

  // 3. 选择一个主推商品，补货后构造库存不足项与订单
  const products = await req('GET',
    `/trade/public/products?category=FRAME&page=1&size=50&storeId=${store}`, undefined, '')
  const productList = Array.isArray(products) ? products : products?.list || []
  const allFrameSkus = productList.flatMap((product) => product.skus || [])
  const frameSku = allFrameSkus.find((sku) => sku.stockState === 'IN_STOCK')
    || allFrameSkus.find((sku) => sku.stockState === 'LOW')
    || allFrameSkus.find((sku) => sku.stockState !== 'OUT')
  if (!frameSku) throw new Error('门店没有可用镜架 SKU，无法构造订单')
  const main = { skuId: frameSku.skuId }
  await tryReq('POST', '/inventory/inbound', {
    storeId: store, skuId: main.skuId, qty: 50, bizNo: `scenario-${TODAY}-inbound`
  }, manager.token)
  const inventory = await req('GET', `/inventory/list?storeId=${store}&size=100`, undefined, manager.token)
  const rows = Array.isArray(inventory) ? inventory : inventory?.list || []
  const low = rows.find((row) => row.skuId !== main.skuId && row.qty - row.locked > 5)
  if (low) {
    await tryReq('POST', '/inventory/stocktake', {
      storeId: store, skuId: low.skuId, actualQty: Number(low.locked || 0) + 1,
      reason: '演示数据：库存预警', bizNo: `scenario-${TODAY}-low`
    }, manager.token)
  }
  console.log('OK 库存不足商品')

  async function ensurePaid(requestId, { refund = false, daysAgo = 0 } = {}) {
    const created = await req('POST', '/trade/orders', {
      storeId: store, memberId: member, requestId,
      items: [{ skuId: main.skuId, qty: 1 }]
    }, customer.token)
    const orderNo = created.orderNo
    let detail = (await req('GET', '/trade/orders/' + orderNo, undefined, customer.token)).order
    const fresh = ['PENDING_AUDIT', 'PENDING_PAY'].includes(detail.status)
    if (detail.status === 'PENDING_AUDIT') {
      await tryReq('POST', `/trade/orders/${orderNo}/audit?pass=true&remark=${encodeURIComponent('演示数据审核')}`, undefined, manager.token)
      detail = (await req('GET', '/trade/orders/' + orderNo, undefined, customer.token)).order
    }
    if (detail.status === 'PENDING_PAY') {
      await tryReq('POST', `/trade/orders/${orderNo}/pay`, undefined, customer.token)
      detail = (await req('GET', '/trade/orders/' + orderNo, undefined, customer.token)).order
    }
    if (refund) {
      await tryReq('POST', `/trade/orders/${orderNo}/refund-request`, {
        type: 'REFUND', reason: '演示数据：待审批退款'
      }, customer.token)
    } else if (fresh && daysAgo > 0 && detail.payTime) {
      sql(`UPDATE ml_trade.order_main SET create_time=DATE_SUB(create_time,INTERVAL ${daysAgo} DAY),
        pay_time=DATE_SUB(pay_time,INTERVAL ${daysAgo} DAY) WHERE order_no='${orderNo}'`)
    }
    return orderNo
  }

  // 4. 待审批退款
  await ensurePaid(`scenario-${TODAY}-refund`, { refund: true })
  console.log('OK 待审批退款')

  // 5. 最近 30 天经营数据（每 2 天一笔，均为已支付待加工订单）
  let paid = 0
  for (let daysAgo = 0; daysAgo < 30; daysAgo += 2) {
    const orderNo = await ensurePaid(`scenario-${TODAY}-history-${daysAgo}`, { daysAgo })
    if (orderNo) paid++
  }
  console.log(`OK 最近 30 天经营数据 ${paid} 笔，待处理加工任务来自已支付订单`)
  console.log('演示场景补齐完成。')
}

main().catch((error) => {
  console.error('[FAIL]', error.message)
  process.exitCode = 1
})
