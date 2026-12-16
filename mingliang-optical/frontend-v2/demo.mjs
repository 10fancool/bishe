// Run through deploy/verify/run-phase1.ps1 only. No demo routes or credentials go into dist.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { createInterface } from 'node:readline/promises'
import { preview } from 'vite'

const smoke = process.argv.includes('--smoke')
const gateway = 'http://127.0.0.1:18100'
function sql(statement) {
  return execFileSync('mysql.exe', ['--no-defaults', '--protocol=tcp', '-h127.0.0.1', '--port=33759', '-uroot',
    '--batch', '--raw', '--skip-column-names', '--default-character-set=utf8mb4'],
  { input: statement + ';\n', encoding: 'utf8' }).trim()
}
assert.ok(process.env.ML_TEST_DATADIR && process.env.MYSQL_PWD)
assert.equal(resolve(sql('SELECT @@datadir')), resolve(process.env.ML_TEST_DATADIR))
assert.equal(sql('SELECT @@port'), '33759')
assert.equal(sql("SELECT COUNT(*) FROM ml_trade.schema_migration WHERE version_no=52"), '1')
assert.equal(sql("SELECT COUNT(*) FROM ml_trade.schema_migration WHERE version_no=53"), '1')

const credentials = randomUUID().replaceAll('-', '').slice(0, 16)
const people = [
  ['customer','CONSUMER','顾客甲'], ['other','CONSUMER','顾客乙'], ['sales','SALES','门店销售'],
  ['optometry','OPTOMETRY','验光师'], ['manager','STORE_MGR','店长'], ['audit','ORDER_AUDIT','订单审核'],
  ['lab','LAB','加工'], ['quality','QC','质检'], ['ops','HQ_OPS','总部运营']
]
const servers = []
const sessions = new Map()

async function request(user, path, body) {
  const response = await fetch(gateway + '/api' + path, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { authorization: 'Bearer ' + sessions.get(user), 'content-type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(20000)
  })
  const result = await response.json()
  assert.equal(result.code, 0, `${path}: ${result.msg}`)
  return result.data
}

async function seedBusiness(customer) {
  const sku = Number(sql(`SELECT s.id FROM ml_trade.product_sku s
    JOIN ml_trade.product_spu p ON p.id=s.spu_id
    JOIN ml_inventory.inventory i ON i.sku_id=s.id AND i.store_id=1
    WHERE p.category='FRAME' AND p.status=1 AND s.status=1 ORDER BY i.qty DESC LIMIT 1`))
  assert.ok(sku)
  const order = () => request('customer', '/trade/orders', { memberId: customer, storeId: 1,
    requestId: randomUUID(), items: [{ skuId: sku, qty: 1 }] })
  const approve = (no) => request('audit', '/trade/orders/' + no + '/audit?pass=true', null)
  const pay = (no) => request('customer', '/trade/orders/' + no + '/pay', null)
  await request('manager', '/inventory/inbound', { storeId: 1, skuId: sku, qty: 34 })
  await order()
  await approve((await order()).orderNo)
  for (let day = 0; day < 30; day++) {
    const { orderNo } = await order()
    assert.match(orderNo, /^MO[0-9A-Za-z]+$/)
    await approve(orderNo)
    await pay(orderNo)
    if (day === 0) {
      await request('customer', '/trade/orders/' + orderNo + '/refund-request',
        { type: 'REFUND', reason: '答辩演示：待审核退款' })
    } else {
      // Retain real state transitions and spread the disposable sales history across the reporting window.
      sql(`UPDATE ml_trade.order_main SET create_time=DATE_SUB(create_time,INTERVAL ${day} DAY),
        pay_time=DATE_SUB(pay_time,INTERVAL ${day} DAY) WHERE order_no='${orderNo}'`)
    }
  }
  await request('optometry', '/store/optometry', {
    memberId: customer, storeId: 1, optometristId: 1, examDate: sql('SELECT CURDATE()'),
    odSph: -7, osSph: -6.5, odCyl: -1, osCyl: -0.5, odAxis: 170, osAxis: 10, pd: 63, examType: 'COMPUTER'
  })
  const coupon = Number(sql(`INSERT INTO ml_trade.coupon_template
    (code,name,type,threshold_amount,discount_value,total_count,per_member_limit,issued_count,valid_from,valid_to,status)
    VALUES ('DEFENSE','答辩体验券','FIXED',1,10,20,1,0,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 14 DAY,1);
    SELECT LAST_INSERT_ID()`))
  assert.ok(coupon)
  await request('customer', `/trade/coupons/claim?memberId=${customer}&templateId=${coupon}`, null)
  const lowSku = Number(sql(`SELECT sku_id FROM ml_inventory.inventory
    WHERE store_id=1 AND locked=0 AND sku_id<>${sku} ORDER BY sku_id LIMIT 1`))
  if (lowSku) await request('manager', '/inventory/stocktake',
    { storeId: 1, skuId: lowSku, actualQty: 0, reason: '答辩演示：库存预警' })
  console.log('PASS demo order states, 30 days of sales, lab, prescription review, refund and coupon')
}
try {
  for (const [index, app] of ['customer','console','admin'].entries()) {
    const port = 19181 + index
    const origin = 'http://127.0.0.1:' + port
    const server = await preview({
      root: fileURLToPath(new URL('./apps/' + app, import.meta.url)),
      configFile: false, envFile: false, logLevel: 'error',
      preview: { host:'127.0.0.1', port, strictPort:true,
        proxy: { '/api': { target:gateway, changeOrigin:true } } }
    })
    servers.push(server)
    const html = await fetch(origin + '/login', { headers:{ accept:'text/html' } })
    assert.match(await html.text(), /<div id="app"/)
    const stores = await (await fetch(origin + '/api/store/public/stores')).json()
    assert.equal(stores.code, 0)
    assert.ok(stores.data.some(s => s.id === 1))
    if (!smoke) console.log(app, origin)
  }
  const image = await fetch('http://127.0.0.1:19181/api/trade/images/frame-titanium.jpg')
  assert.equal(image.status, 200)
  assert.match(image.headers.get('cache-control') ?? '', /max-age=3600/)
  assert.match(image.headers.get('content-type'), /image\/jpeg/)
  assert.ok((await image.arrayBuffer()).byteLength > 100)
  const ids = []
  for (const [name, role, label] of people) {
    const consumer = role === 'CONSUMER'
    const member = consumer ? Number(sql("INSERT INTO ml_user.member(name,phone,store_id,points) VALUES ('答辩" +
      label + "','demo" + randomUUID().slice(0,8) + "',1,5000); SELECT LAST_INSERT_ID()")) : null
    const user = 'stage3_' + name
    sql("INSERT INTO ml_user.sys_user(username,password,real_name,store_id,member_id,status) VALUES ('" +
      user + "','" + credentials + "','答辩" + label + "'," + (role === 'HQ_OPS' ? 'NULL' : '1') + "," + member + ",1);" +
      "INSERT INTO ml_user.sys_user_role(user_id,role_id) SELECT LAST_INSERT_ID(),id FROM ml_user.sys_role WHERE code='" + role + "'")
    const auth = await (await fetch(gateway + '/api/user/login', {
      method:'POST', headers:{ 'content-type':'application/json' }, body:JSON.stringify({username:user,password:credentials})
    })).json()
    assert.ok(auth.data?.roles.includes(role), 'Demo login failed for ' + role)
    sessions.set(name, auth.data.token)
    if (consumer) ids.push(member)
    if (!smoke) console.log(label, user)
  }
  // A prior booking for the check-in scene and fresh availability for the booking scene.
  sql("UPDATE ml_store.optometrist SET user_id=(SELECT id FROM ml_user.sys_user WHERE username='stage3_optometry') WHERE id=1;" +
    "INSERT INTO ml_store.schedule_slot(store_id,optometrist_id,work_date,start_time,end_time,capacity,booked,status) VALUES " +
    "(1,1,CURDATE(),'08:03','08:33',1,1,1);" +
    "INSERT INTO ml_store.appointment(appointment_no,member_id,store_id,optometrist_id,slot_id,appoint_date,start_time,status,create_time) " +
    "VALUES ('DEMO-CHECKIN'," + ids[0] + ",1,1,LAST_INSERT_ID(),CURDATE(),'08:03','BOOKED',NOW());" +
    "INSERT INTO ml_store.schedule_slot(store_id,optometrist_id,work_date,start_time,end_time,capacity,booked,status) " +
    "WITH RECURSIVE days AS (SELECT 1 n UNION ALL SELECT n+1 FROM days WHERE n<14) " +
    "SELECT 1,1,CURDATE()+INTERVAL n DAY,t.start,t.finish,2,0,1 FROM days " +
    "CROSS JOIN (SELECT '09:03:00' start,'09:33:00' finish UNION ALL SELECT '14:03:00','14:33:00') t")
  const tomorrow = sql('SELECT CURDATE()+INTERVAL 1 DAY')
  const response = await fetch(gateway + '/api/store/public/availability?date=' + tomorrow)
  assert.ok((await response.json()).data.some(s => s.storeId === 1 && s.availableCount >= 2))
  assert.equal(sql("SELECT COUNT(DISTINCT work_date) FROM ml_store.schedule_slot WHERE store_id=1 AND start_time='09:03:00' AND work_date>CURDATE()"), '14')
  await seedBusiness(ids[0])
  console.log('PASS demo 3 previews, gateway, product image, 9 roles, check-in fixture and availability')
  if (!smoke) {
    console.log('本次临时密码', credentials)
    console.log('答辩主线使用顾客甲、店长、验光师和订单审核四个账号。请将三个员工账号分别放在浏览器配置文件中。')
    console.log('中华城店预约 DEMO-CHECKIN 已为顾客甲准备好。从当日签到开始，沿本轮处方和订单演示到取镜。')
    const input = createInterface({ input:process.stdin, output:process.stdout })
    try { await input.question('按回车结束演示并清理本轮临时实例。') } finally { input.close() }
  }
} finally {
  await Promise.all(servers.map(({ httpServer }) => new Promise(done => {
    httpServer.close(done)
    httpServer.closeAllConnections()
  })))
}
