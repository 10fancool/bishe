import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { resolve } from 'node:path'

export async function verifyBusiness({ sql, post, get, request, members, sku, rx, correction, client, store, visit }) {
  assert.equal(resolve(sql('SELECT @@datadir')), resolve(process.env.ML_TEST_DATADIR))
  assert.equal(sql('SELECT @@port'), '33759')
  const user = 'CONSUMER', admin = 'SYS_ADMIN', mgr = 'STORE_MGR'
  const lens = Number(sql("SELECT k.id FROM ml_trade.product_sku k JOIN ml_trade.product_spu p ON p.id=k.spu_id JOIN ml_inventory.inventory i ON i.sku_id=k.id AND i.store_id=1 WHERE p.category='LENS' AND k.status=1 AND i.qty>i.locked ORDER BY k.id LIMIT 1"))
  assert.ok(lens)
  const orders = '/trade/orders/'
  const qty = id => Number(sql('SELECT qty FROM ml_inventory.inventory WHERE store_id=1 AND sku_id=' + id))
  for (const [lensType, ids, required] of [['STOCK', [sku], false], ['STOCK', [lens], true],
    ['CUSTOM', [sku], true], ['STOCK', [sku, lens], true]]) {
    const { orderNo } = await post(user, '/trade/orders', {
      requestId: randomUUID(), storeId: 1, memberId: members, lensType, items: ids.map(skuId => ({ skuId, qty: 1 }))
    })
    const path = orders + orderNo
    assert.equal((await get(user, path)).order.requiresPrescription, required)
    assert.equal((await get(mgr, path)).order.requiresPrescription, required)
    if (ids.length === 1) {
      await post(user, path + '/advance?target=CANCELLED')
      continue
    }
    await post(admin, path + '/audit?pass=true')
    const before = ids.map(qty)
    const blocked = async () => {
      assert.notEqual((await request(user, path + '/pay')).code, 0)
      assert.equal((await get(user, path)).order.status, 'PENDING_PAY')
      assert.equal(sql("SELECT COUNT(*) FROM ml_trade.lab_order WHERE order_no='" + orderNo + "'"), '0')
      assert.deepEqual(ids.map(qty), before)
    }
    await blocked()
    await client.setViewportSize({ width:390, height:844 })
    await visit(client, '/orders/' + orderNo, '请先绑定有效处方')
    assert.equal(await client.locator('.pay-card button').first().isDisabled(), true)
    await visit(store, '/orders', '退款审核')
    await store.locator('tr').filter({ hasText: orderNo }).getByText('详情').first().click()
    await store.getByText(/支付前须补绑有效处方/).waitFor()
    await visit(store, '/inventory', '其中历史待核对')
    await visit(client, '/home', '当日可约号源')
    assert.notEqual((await request(user, path + '/prescription/' + rx)).code, 0)
    await post(user, path + '/prescription/' + correction.id)
    // Simulate an already bound historical record changing between binding and payment.
    const replaceRx = id => sql("UPDATE ml_trade.order_main SET prescription_id=" + id + " WHERE order_no='" + orderNo + "'")
    replaceRx(rx)
    await blocked()
    replaceRx(correction.id)
    const change = values => sql('UPDATE ml_store.optometry_record SET ' + values + ' WHERE id=' + correction.id)
    change('valid_until=CURDATE()-INTERVAL 1 DAY')
    await blocked()
    change("valid_until=CURDATE()+INTERVAL 1 MONTH,review_status='PENDING'")
    await blocked()
    change("review_status='REJECTED'")
    await blocked()
    change("review_status='APPROVED'")
    await post(user, path + '/prescription/' + correction.id)
    await post(user, path + '/pay')
    assert.notEqual((await request(user, path + '/pay')).code, 0)
    assert.deepEqual(ids.map(qty), before.map(n => n - 1))
    await post(user, path + '/refund-request', { type: 'REFUND', reason: 'phase3' })
    await post(mgr, path + '/refund/review?pass=true')
    assert.deepEqual(ids.map(qty), before)
  }
  console.log('PASS T1 T2 frame, lens, custom, mixed, missing, superseded, expired, pending, rejected, rebind, once-only payment')

  const id = 890123456
  const overview = async () => (await get(mgr, '/inventory/report/overview?storeId=1'))[0]
  const initial = await overview()
  sql('INSERT INTO ml_inventory.inventory(sku_id,store_id,qty,locked,legacy_locked) VALUES (' + id + ',1,10,4,2)')
  const detail = '/inventory/sku/' + id + '?storeId=1'
  const row = await get(mgr, detail)
  assert.deepEqual([row.qty, row.locked, row.legacyLocked, row.available], [10,4,2,6])
  const current = await overview()
  assert.deepEqual(['quantity','locked','legacyLocked','available'].map(k => current[k] - initial[k]), [10,4,2,6])
  assert.equal((await request('SALES', detail, null, 'GET')).code, 403)
  console.log('PASS T3 historical locked stock included once, detail, overview and store scope')
  // Reuse the synthetic row with only historical locks for the four manual movement cases.
  sql('UPDATE ml_inventory.inventory SET legacy_locked=locked WHERE sku_id=' + id)
  assert.equal((await request(mgr, '/inventory/inbound', {skuId:id, storeId:1, qty:1, bizNo:'phase3-prior'})).code, 409)
  const stock = store => Number(sql('SELECT COALESCE(SUM(qty),0) FROM ml_inventory.inventory WHERE store_id=' + store + ' AND sku_id=' + id))
  for (const [kind, value, expected] of [['inbound',3,13],['outbound',2,11],['stocktake',9,9],['transfer',3,6]]) {
    const bizNo = randomUUID()
    const field = kind === 'stocktake' ? 'actualQty' : 'qty'
    const body = { skuId: id, bizNo, [field]: value, ...(kind === 'inbound' ? {} : {reason:'phase3'}),
      ...(kind === 'transfer' ? { fromStoreId:1, toStoreId:2 } : {storeId:1}) }
    const call = data => post(admin, '/inventory/' + kind, data)
    await Promise.all([call(body), call(body)])
    await call(body)
    assert.equal((await request(admin, '/inventory/' + kind, { ...body, [field]: value + 1 })).code, 409)
    assert.equal(stock(1), expected)
    const logs = sql("SELECT GROUP_CONCAT(biz_type ORDER BY biz_type) FROM ml_inventory.stock_log WHERE biz_no='" + bizNo + "'")
    assert.equal(logs, kind === 'transfer' ? 'TRANSFER_IN,TRANSFER_OUT' : kind.toUpperCase())
    if (kind === 'transfer') assert.equal(stock(2), 3)
    else assert.equal((await request(mgr, '/inventory/' + kind, body)).code, 409)
  }
  const failure = { skuId:id, fromStoreId:1, toStoreId:2, qty:3, reason:'phase3', bizNo:randomUUID() }
  assert.notEqual((await request(admin, '/inventory/transfer', failure)).code, 0)
  assert.deepEqual([stock(1), stock(2)], [6,3])
  assert.equal(sql("SELECT COUNT(*) FROM ml_inventory.manual_stock_request WHERE biz_no='" + failure.bizNo + "'"), '0')
  // The destination cannot accept another unit. The already-debited source must roll back too.
  sql('UPDATE ml_inventory.inventory SET qty=2147483647 WHERE sku_id=' + id + ' AND store_id=2')
  assert.notEqual((await request(admin, '/inventory/transfer', { ...failure, qty:1 })).code, 0)
  assert.deepEqual([stock(1), stock(2)], [6,2147483647])
  assert.equal(sql("SELECT COUNT(*) FROM ml_inventory.stock_log WHERE biz_no='" + failure.bizNo + "'"), '0')
  sql('UPDATE ml_inventory.inventory SET qty=3 WHERE sku_id=' + id + ' AND store_id=2')
  await post(admin, '/inventory/transfer', { ...failure, qty:1 })
  assert.deepEqual([stock(1), stock(2)], [5,4])
  await post(admin, '/inventory/transfer', { skuId:id, fromStoreId:2, toStoreId:1, qty:1, reason:'legacy' })
  await post(mgr, '/inventory/outbound', { skuId:id, storeId:1, qty:1, reason:'legacy' })
  await post(mgr, '/inventory/stocktake', { skuId:id, storeId:1, actualQty:6, reason:'legacy' })
  await post(mgr, '/inventory/inbound', { skuId:id, storeId:1, qty:1 })
  assert.equal(stock(1), 7)
  console.log('PASS T4 concurrent manual inventory requests, lost response retry, payload and operator conflicts, conservation, rollback, legacy calls')
}
