// Only run against a disposable local MySQL instance and a test gateway.
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { resolve } from 'node:path'
import assert from 'node:assert/strict'
import { setTimeout as pause } from 'node:timers/promises'

function sql(statement) {
  return execFileSync('mysql', [
    '--no-defaults', '--protocol=tcp', '-h127.0.0.1', '--port=33759',
    '-uroot', '--batch', '--raw', '--skip-column-names', '--default-character-set=utf8mb4'
  ], { input: statement + ';\n', encoding: 'utf8' }).trim()
}
assert.ok(process.env.ML_TEST_DATADIR && process.env.MYSQL_PWD)
assert.equal(resolve(sql('SELECT @@datadir')), resolve(process.env.ML_TEST_DATADIR))
assert.equal(sql('SELECT @@port'), '33759')
assert.equal(sql('SELECT COUNT(*) FROM ml_trade.schema_migration WHERE version_no IN (50,51,52,53)'), '4')

const nonce = randomUUID().replaceAll('-', '').slice(0, 12)
const password = randomUUID()
const members = Number(sql(`INSERT INTO ml_user.member(name,phone,store_id,points) VALUES
    ${Array.from({ length: 20 }, (_, i) => `('demo-${i}','test${nonce}-${i}',1,5000)`).join(',')};
    SELECT LAST_INSERT_ID()`))
const username = role => 'verify_' + nonce + role
const tokens = new Map()
let refreshToken
async function request(role, path, body, method = 'POST') {
  const response = await fetch('http://127.0.0.1:18100/api' + path, {
    method, headers: {
      'content-type': 'application/json',
      ...(role ? { authorization: 'Bearer ' + tokens.get(role) } : {})
    }, body: body ? JSON.stringify(body) : undefined, signal: AbortSignal.timeout(20000)
  })
  const json = await response.json()
  return { ...json, code: json.code ?? response.status }
}
function ok(r) {
  if (r.code !== 0) throw new Error(`${r.code} ${r.msg ?? r.message}`)
  return r.data
}
const get = async (role, path) => ok(await request(role, path, undefined, 'GET'))
const post = async (role, path, data) => ok(await request(role, path, data))
const customer = 'CONSUMER', admin = 'SYS_ADMIN', manager = 'STORE_MGR', sales = 'SALES'
for (const [role, store, member] of [[customer, 1, members], [admin, null, null], [manager, 1, null], [sales, 2, null]]) {
  sql(`INSERT INTO ml_user.sys_user(username,password,real_name,store_id,member_id,status)
       VALUES ('${username(role)}','${password}','phase1',${store},${member},1);
       INSERT INTO ml_user.sys_user_role(user_id,role_id)
       SELECT LAST_INSERT_ID(),id FROM ml_user.sys_role WHERE code='${role}'`)
  const session = await post(null, '/user/login', { username: username(role), password })
  assert.ok(session.roles.includes(role))
  tokens.set(role, session.token)
  if (role === customer) refreshToken = session.refreshToken
}
console.log('PASS test accounts authenticated on isolated gateway')
const summaryPath = '/trade/report/summary?dateFrom=2000-01-01&dateTo=2099-12-31'
async function report(role) {
  const summary = await get(role, summaryPath)
  const net = summary.total.totalAmount
  for (const section of ['daily', 'categories', 'stores']) {
    const sum = summary[section].reduce((sum, row) => sum + Math.round(row.amount * 100), 0)
    assert.equal(sum, Math.round(net * 100), section)
  }
  if (role === manager) assert.ok(summary.stores.every(s => s.storeId === 1))
  return net
}
const baseline = await report(admin)
await report(manager)
assert.equal((await request(customer, summaryPath, null, 'GET')).code, 403)
assert.ok((await get(manager, '/inventory/report/overview')).every(r => r.storeId === 1))
console.log('PASS scope and net revenue by day, store and category', baseline)

const sku = Number(sql(`SELECT s.id FROM ml_trade.product_sku s JOIN ml_trade.product_spu p ON p.id=s.spu_id
    JOIN ml_inventory.inventory i ON i.sku_id=s.id AND i.store_id=1
    WHERE p.category='FRAME' AND s.status=1 AND s.price>=10 AND i.qty-i.locked>=3 ORDER BY s.id LIMIT 1`))
assert.ok(sku)
const balance = () => sql(`SELECT qty,locked FROM ml_inventory.inventory WHERE sku_id=${sku} AND store_id=1`)
const points = () => Number(sql(`SELECT points FROM ml_user.member WHERE id=${members}`))
const before = balance()
const orders = '/trade/orders'
const base = { storeId: 1, memberId: members, pointsToUse: 100,
  items: [{ skuId: sku, qty: 1 }, { skuId: sku, qty: 1 }] }
const body = { ...base, requestId: nonce }
const { orderNo: no, totalAmount } = await post(customer, orders, body)
const path = orders + '/' + no
const race = (n, callback) => Promise.all(Array.from({length: n}, (_, i) => callback(i)))
const successes = responses => responses.filter(r => r.code === 0).length
assert.ok((await race(4, () => post(customer, orders, body))).every(o => o.orderNo === no))
assert.equal(points(), 4900)
const reservation = () => sql(`SELECT status,quantity FROM ml_inventory.stock_reservation WHERE order_no='${no}'`)
assert.equal(reservation(), 'RESERVED\t2')
assert.equal((await request(sales, path, null, 'GET')).code, 403)
const detail = async () => (await get(customer, path)).order
const first = await detail()
assert.ok(first.memberName && first.storeName)
console.log('PASS duplicate requests, batched names, scoped order, points and aggregated reservations')
await post(admin, path + '/audit?pass=true')
assert.ok((await detail()).payDeadline)
const paid = await race(5, () => request(customer, path + '/pay'))
if (!successes(paid)) ok(paid[0])
assert.equal(successes(paid), 1)
assert.equal(reservation(), 'CONFIRMED\t2')
assert.equal((await detail()).status, 'PENDING_LAB')
assert.equal(await report(admin), baseline + totalAmount)
assert.equal(points(), 4900 + Math.min(2000, Math.floor(totalAmount)))
console.log('PASS concurrent payments and discounted revenue allocation')
await post(customer, path + '/refund-request', { type: 'REFUND', reason: 'x'.repeat(500) })
const refunded = await race(4, () => request(manager, path + '/refund/review?pass=true'))
if (!successes(refunded)) ok(refunded[0])
assert.equal(successes(refunded), 1)
assert.equal((await detail()).status, 'REFUNDED')
assert.equal(reservation(), 'RETURNED\t2')
assert.equal(sql(`SELECT status FROM ml_trade.lab_order WHERE order_no='${no}'`), 'CANCELLED')
assert.equal(points(), 5000)
assert.equal(balance(), before)
assert.equal(await report(admin), baseline)
console.log('PASS refund exactly once, inventory and points restored, lab closed')

const create = async (options = {}) => {
  const order = await post(customer, orders, { ...base, requestId: randomUUID(), ...options })
  return orders + '/' + order.orderNo
}
const state = async url => (await get(customer, url)).order
const waitUntil = async (predicate, message) => {
  for (let n = 0; n < 40; n++) {
    if (await predicate()) return
    await pause(500)
  }
  throw new Error(message)
}
const cancel = '/advance?target=CANCELLED'
const template = Number(sql(`INSERT INTO ml_trade.coupon_template
  (code,name,type,threshold_amount,discount_value,total_count,per_member_limit,issued_count,valid_from,valid_to,status)
  VALUES ('t${nonce}','test','FIXED',1,1.01,20,1,0,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY,1);
  SELECT LAST_INSERT_ID()`))
const availablePath = '/trade/coupons/available?memberId=' + members
assert.ok((await get(customer, availablePath)).some(t => t.id === template))
const claims = await race(6, () => request(customer, '/trade/coupons/claim?memberId=' + members + '&templateId=' + template))
assert.equal(successes(claims), 1)
assert.ok(!(await get(customer, availablePath)).some(t => t.id === template))
const memberCouponId = ok(claims.find(r => r.code === 0)).id
const couponState = () => sql(`SELECT status FROM ml_trade.member_coupon WHERE id=${memberCouponId}`)
const cancelled = await create({ memberCouponId })
assert.equal(couponState(), 'USED')
assert.equal(successes(await race(5, () => request(customer, cancelled + cancel))), 1)
assert.equal(balance(), before)
assert.equal(points(), 5000)
assert.equal(couponState(), 'UNUSED')
console.log('PASS coupon claim limit and cancellation restore')
assert.notEqual((await request(customer, orders, { ...base, items: [{ skuId: sku, qty: 999999 }] })).code, 0)
assert.equal(balance(), before)
assert.equal(points(), 5000)
const expired = await create({ memberCouponId })
await post(admin, expired + '/audit?pass=true')
assert.equal(couponState(), 'USED')
sql(`UPDATE ml_trade.order_main SET pay_deadline=NOW()-INTERVAL 1 MINUTE WHERE order_no='${expired.split('/').pop()}'`)
assert.notEqual((await request(customer, expired + '/pay')).code, 0)
await waitUntil(() => sql(`SELECT status FROM ml_trade.order_main WHERE order_no='${expired.split('/').pop()}'`) === 'CANCELLED',
    'Test recycle interval must be <= 3s and initial delay elapsed')
await waitUntil(() => points() === 5000 && balance() === before, 'expired order recovery')
assert.equal(couponState(), 'UNUSED')
console.log('PASS cancellation race, failed reservation rollback, expiry and compensation')

// 场景 05：待审核超过两小时仍需保留有效预占，不得被支付超时回收任务误释放。
const oldAudit = await create()
const oldAuditNo = oldAudit.split('/').pop()
sql(`UPDATE ml_trade.order_main SET create_time=NOW()-INTERVAL 3 HOUR WHERE order_no='${oldAuditNo}'`)
await pause(4000)
assert.equal(await state(oldAudit).then(o => o.status), 'PENDING_AUDIT')
assert.equal(sql(`SELECT status FROM ml_inventory.stock_reservation WHERE order_no='${oldAuditNo}'`), 'RESERVED')
await post(customer, oldAudit + cancel)
await waitUntil(() => points() === 5000 && balance() === before, 'audit timeout order cleanup')
console.log('PASS pending audit over two hours keeps reservation and is not auto-cancelled')

// 场景 04：同一待审核订单并发审核，只有一个请求能改变状态。
const auditRace = await create()
const auditRacePath = auditRace + '/audit?pass=true'
const audits = await race(4, () => request(admin, auditRacePath))
assert.equal(successes(audits), 1)
await post(customer, auditRace + cancel)
await waitUntil(() => points() === 5000 && balance() === before, 'concurrent audit cleanup')
console.log('PASS concurrent audit succeeds exactly once')

const rx = Number(sql(`INSERT INTO ml_store.optometry_record(record_no,member_id,store_id,exam_date,valid_until,review_status,owner_user_id)
    VALUES ('rx${nonce}',${members},1,CURDATE(),CURDATE()+INTERVAL 1 MONTH,'PENDING',-1); SELECT LAST_INSERT_ID()`))
const rxPath = '/store/optometry/' + rx
assert.notEqual((await request(customer, orders, { ...base, prescriptionId: rx })).code, 0)
const reviewed = await race(4, () => request(manager, rxPath + '/review?pass=true&remark=valid'))
if (!successes(reviewed)) ok(reviewed[0])
assert.equal(successes(reviewed), 1)
const lens = Number(sql(`SELECT s.id FROM ml_trade.product_sku s JOIN ml_trade.product_spu p ON s.spu_id=p.id
    JOIN ml_inventory.inventory i ON s.id=i.sku_id AND i.store_id=1 WHERE p.category='LENS' AND s.status=1
    AND i.qty>i.locked ORDER BY s.id LIMIT 1`))
assert.ok(lens)
const processing = await create({ prescriptionId: rx, lensType: 'CUSTOM', memberCouponId,
  items: [{ skuId: sku, qty: 1 }, { skuId: lens, qty: 1 }] })
assert.equal((await state(processing)).prescriptionNo, 'rx' + nonce)
await post(admin, processing + '/audit?pass=true')
const processNo = processing.split('/').pop()
const job = `biz_no='${processNo}' AND task_type='PAY'`
// Fail the local commit after stock confirmation, then release only our artificial conflict.
sql(`INSERT INTO ml_trade.lab_order(lab_no,order_no,store_id,member_id) VALUES ('test${nonce}','${processNo}',1,${members})`)
const accepted = await request(customer, processing + '/pay')
assert.equal(accepted.code, 503)
assert.equal((await state(processing)).pendingAction, 'PAY')
assert.deepEqual(await get(customer, processing + '/next'), [])
assert.notEqual((await request(customer, processing + cancel)).code, 0)
assert.equal(sql(`SELECT COUNT(*) FROM ml_inventory.stock_reservation WHERE order_no='${processNo}' AND status='CONFIRMED'`), '2')
sql(`DELETE FROM ml_trade.lab_order WHERE lab_no='test${nonce}' AND order_no='${processNo}';
     UPDATE ml_trade.business_compensation SET next_retry_time=NOW() WHERE ${job}`)
await waitUntil(() => sql(`SELECT status FROM ml_trade.business_compensation WHERE ${job}`) === 'DONE', 'retry payment')
assert.equal(sql(`SELECT COUNT(*) FROM ml_inventory.stock_log WHERE biz_no='${processNo}' AND biz_type='CONFIRM'`), '2')
assert.equal((await state(processing)).status, 'PENDING_LAB')
assert.equal(await report(admin), baseline + (await state(processing)).totalAmount)
console.log('PASS prescription review race, payment retry after local rollback, no second deduction')

const lab = (await get(manager, '/trade/lab/by-order/' + processNo))[0].labNo
const labPath = '/trade/lab/' + lab
const advance = () => post(manager, labPath + '/advance')
for (let step = 0; step < 3; step++) await advance()
await post(manager, labPath + '/fail?reason=rework')
const nodes = await get(manager, labPath + '/nodes')
assert.ok(nodes.slice(0, 3).every(n => n.status === 'PENDING' && !n.finishTime && !n.operator))
for (let step = 0; step < nodes.length; step++) await advance()
const pickup = await state(processing)
assert.ok(pickup.arrivedTime && pickup.status === 'PENDING_PICKUP' && pickup.pickupCode)
assert.equal(successes(await race(4, () => request(manager, processing + '/pickup?code=' + pickup.pickupCode))), 1)
assert.ok((await state(processing)).finishTime)
await post(customer, processing + '/refund-request', { type: 'RETURN', reason: 'fixture' })
// Introduce a mismatch only on the synthetic lens line and exhaust the retry budget.
const line = `order_no='${processNo}' AND sku_id=${lens}`
sql(`UPDATE ml_inventory.stock_reservation SET status='RESERVED' WHERE ${line}`)
assert.equal((await request(manager, processing + '/refund/review?pass=true')).code, 503)
assert.equal((await state(processing)).pendingAction, 'REFUND')
assert.equal(couponState(), 'USED')
assert.equal(sql(`SELECT COUNT(*) FROM ml_inventory.stock_log WHERE biz_no='${processNo}' AND biz_type='RETURN'`), '0')
const refundJob = `biz_no='${processNo}' AND task_type='REFUND'`
sql(`UPDATE ml_trade.business_compensation SET retry_count=7,next_retry_time=NOW() WHERE ${refundJob}`)
await waitUntil(() => sql(`SELECT status FROM ml_trade.business_compensation WHERE ${refundJob}`) === 'MANUAL', 'failed return escalation')
const tasks = await get(admin, '/trade/compensations')
const failed = tasks.find(t => t.orderNo === processNo && t.taskType === 'REFUND')
assert.ok(failed && !failed.requestData)
const retry = '/trade/compensations/' + failed.id + '/retry'
assert.equal((await request(manager, retry)).code, 403)
sql(`UPDATE ml_inventory.stock_reservation SET status='CONFIRMED' WHERE ${line}`)
await post(admin, retry)
await waitUntil(() => sql(`SELECT COUNT(*) FROM ml_trade.business_compensation WHERE biz_no='${processNo}' AND status<>'DONE'`) === '0', 'return recovery')
assert.equal((await state(processing)).status, 'REFUNDED')
assert.equal((await request(admin, retry)).code, 409)
console.log('PASS failed refund rollback, manual escalation, authorized retry')
assert.equal(points(), 5000)
assert.equal(balance(), before)
assert.equal(couponState(), 'UNUSED')
assert.equal(await report(admin), baseline)
console.log('PASS QC rework, arrival, concurrent pickup, return after completion', {
  paid: (await state(processing)).totalAmount, netAfterRefund: (await report(admin)) - baseline, inventoryBeforeAndAfter: before,
  points: points(), coupon: couponState(), pendingTasks: (await get(admin, '/trade/compensations')).filter(t => t.orderNo === processNo).length
})

const slotId = Number(sql(`INSERT INTO ml_store.schedule_slot(store_id,optometrist_id,work_date,start_time,end_time,capacity,status)
    SELECT 1,1,GREATEST(COALESCE(MAX(work_date),CURDATE()),CURDATE())+INTERVAL 1 DAY,'10:00','11:00',5,1
    FROM ml_store.schedule_slot; SELECT LAST_INSERT_ID()`))
const appointmentPath = '/store/appointments'
const book = i => request(manager, appointmentPath, {
  memberId: members + i, storeId: 1, slotId, optometristId: 1, delegationReason: 'fixture', requestId: randomUUID()
})
const booked = await race(20, book)
if (!successes(booked)) ok(booked[0])
assert.equal(successes(booked), 5)
const occupancy = () => Number(sql(`SELECT booked FROM ml_store.schedule_slot WHERE id=${slotId}`))
assert.equal(occupancy(), 5)
const winner = booked.findIndex(r => r.code === 0)
const booking = ok(booked[winner])
assert.equal(successes(await race(5, () => request(manager, appointmentPath + '/' + booking.id + '/cancel'))), 1)
assert.equal(occupancy(), 4)
assert.notEqual((await book(booked.findIndex((r, i) => r.code === 0 && i !== winner))).code, 0)
assert.equal(occupancy(), 4)
assert.equal(successes(await race(4, () => book(winner))), 1)
assert.equal(occupancy(), 5)
console.log('PASS 20 bookings for 5 places, duplicate rejection, concurrent release and rebooking')

// 场景 02：20 个并发请求抢 10 件库存，最多成功预占 10 件。
const concurrentSpu = Number(sql(`INSERT INTO ml_trade.product_spu(name,category,status)
    VALUES ('并发验收商品','FRAME',1); SELECT LAST_INSERT_ID()`))
const concurrentSku = Number(sql(`INSERT INTO ml_trade.product_sku(spu_id,sku_code,spec,price,status)
    VALUES (${concurrentSpu},'conc-${nonce}','test',100,1); SELECT LAST_INSERT_ID()`))
sql(`INSERT INTO ml_inventory.inventory(sku_id,sku_name,store_id,qty,locked,warn_threshold,version)
    VALUES (${concurrentSku},'并发验收商品',1,10,0,5,0)`)
const stockRace = await race(20, () => request(customer, orders, {
  storeId: 1, memberId: members, requestId: randomUUID(),
  items: [{ skuId: concurrentSku, qty: 1 }]
}))
assert.equal(successes(stockRace), 10)
assert.equal(sql(`SELECT CONCAT(qty,':',locked) FROM ml_inventory.inventory
    WHERE sku_id=${concurrentSku} AND store_id=1`), '10:10')
console.log('PASS 20 concurrent orders reserve at most 10 units')

const refreshed = await race(5, () => request(null, '/user/token/refresh', { refreshToken }))
assert.equal(successes(refreshed), 1)
assert.equal((await request(null, '/user/token/refresh', { refreshToken })).code !== 0, true)
assert.ok(!(await get(admin, '/trade/compensations')).some(task => task.orderNo === processNo))
console.log('PASS refresh token rotation, compensation queue drained')

if (process.argv.includes('--frontend')) {
  const { verifyFrontend } = await import('./phase2.mjs')
  await verifyFrontend({ sql, post, get, request, username, password, members, sku, rx, tokens })
}
