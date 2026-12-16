import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { basename, dirname, resolve } from 'node:path'
import { tmpdir } from 'node:os'

const gateway = 'http://127.0.0.1:18100'
const nonce = randomBytes(6).toString('hex')
const accountPrefix = 'load' + nonce
const args = ['--no-defaults', '--protocol=tcp', '-h127.0.0.1', '--port=33759', '-uroot',
  '--batch', '--raw', '--skip-column-names', '--default-character-set=utf8mb4', '--connect-timeout=3']
function sql(input) {
  const result = spawnSync('mysql.exe', args, { input: input + ';\n', windowsHide: true, encoding: 'utf8' })
  if (result.status !== 0) throw Error('Isolated SQL failed: ' + (result.stderr || '').split('\n')[0].slice(0, 160))
  return result.stdout.trim()
}
export function verifyInstance() {
  assert.ok(process.env.ML_TEST_DATADIR && /^[a-f0-9]{32}$/.test(process.env.MYSQL_PWD))
  const data = resolve(process.env.ML_TEST_DATADIR)
  const work = dirname(data)
  assert.equal(dirname(work), resolve(tmpdir()))
  assert.match(basename(work), /^ml-phase1-[a-f0-9]{32}$/)
  assert.equal(basename(data), 'data')
  assert.equal(resolve(sql('SELECT @@datadir')), data)
  assert.equal(sql('SELECT @@port, @@bind_address'), '33759\t127.0.0.1')
  assert.equal(sql('SELECT GROUP_CONCAT(version_no ORDER BY version_no) FROM ml_trade.schema_migration'), '50,51,52,53')
  return work
}
export function isolatedSql(input) {
  verifyInstance()
  return sql(input)
}
export async function api(path, body, token) {
  const response = await fetch(gateway + '/api' + path, {
    method: body ? 'POST' : 'GET', redirect: 'error', signal: AbortSignal.timeout(20000),
    headers: { 'content-type': 'application/json', ...(token ? { authorization: 'Bearer ' + token } : {}) },
    body: body && JSON.stringify(body)
  })
  const reply = await response.json()
  if (!response.ok || reply.code !== 0) throw Error(`Fixture ${path} HTTP ${response.status} code ${reply.code}`)
  return reply.data
}

export async function accounts() {
  const password = randomBytes(16).toString('hex')
  const members = Array.from({ length: 50 }, (_, i) => `('${accountPrefix}-${i}', 'load-${i}', 1, 0)`)
  const ids = sql(`INSERT INTO ml_user.member(phone,name,store_id,points) VALUES ${members.join(',')};
    INSERT INTO ml_user.sys_user(username,password,real_name,member_id,store_id,status)
      SELECT phone,'${password}',name,id,1,1 FROM ml_user.member WHERE phone LIKE '${accountPrefix}-%';
    INSERT INTO ml_user.sys_user_role(user_id,role_id)
      SELECT u.id,r.id FROM ml_user.sys_user u JOIN ml_user.sys_role r ON r.code='CONSUMER'
      WHERE u.username LIKE '${accountPrefix}-%';
    SELECT member_id,username FROM ml_user.sys_user WHERE username LIKE '${accountPrefix}-%' ORDER BY member_id`)
    .split(/\r?\n/).map(line => line.split('\t'))
  assert.equal(ids.length, 50)
  const users = []
  for (const [id, username] of ids) {
    const session = await api('/user/login', { username, password })
    assert.ok(session.token && session.memberId === +id && session.roles.includes('CONSUMER'))
    users.push({ memberId: +id, token: session.token })
  }
  assert.equal(new Set(users.map(u => u.memberId)).size, 50)
  return users
}

export const endpoints = {
  products: '/trade/public/products?storeId=1&page=1&size=12',
  stock: '/inventory/public/stock-states', orders: '/trade/orders', slots: '/store/appointments'
}
export const inventory = 20, capacity = 10
export function fixtures(wave) {
  const [sku, slot] = sql(`INSERT INTO ml_trade.product_sku(spu_id,sku_code,spec,price,status)
    VALUES (2,'${accountPrefix}-${wave}','load-test',20,1);
    SET @sku=LAST_INSERT_ID();
    INSERT INTO ml_inventory.inventory(sku_id,store_id,sku_name,qty,locked) VALUES (@sku,1,'load-test',${inventory},0);
    INSERT INTO ml_store.schedule_slot(store_id,optometrist_id,work_date,start_time,end_time,capacity,status)
      SELECT 1,1,GREATEST(COALESCE(MAX(work_date),CURDATE()),CURDATE())+INTERVAL 1 DAY,'10:00','11:00',${capacity},1
      FROM ml_store.schedule_slot;
    SELECT @sku,LAST_INSERT_ID()`).split('\t').map(Number)
  assert.ok(sku > 0 && slot > 0)
  return { sku, slot, wave, prefix: accountPrefix + '-' + wave + '-' }
}

export async function warmup({ memberId, token }) {
  const { sku, slot, prefix } = fixtures(0)
  await api(endpoints.orders, { memberId, storeId: 1, items: [{ skuId: sku, qty: 1 }], requestId: prefix+'o' }, token)
  await api(endpoints.slots, { memberId, storeId: 1, optometristId: 1, slotId: slot, requestId: prefix+'a' }, token)
  await api(endpoints.stock, { storeId: 1, skuIds: [sku] })
  const products = await api(endpoints.products)
  // The old rectification report disagreed with the last saved result. Check just the five seed images.
  const images = []
  for (let id = 1; id <= 5; id++) {
    const path = products.list.find(p => p.spuId === id)?.image
    assert.match(path || '', /^\/api\/trade\/images\/[a-z0-9-]+\.jpg$/)
    const response = await fetch(gateway + path, { redirect: 'error', signal: AbortSignal.timeout(5000) })
    const bytes = new Uint8Array(await response.arrayBuffer())
    const ok = response.status === 200 && response.headers.get('content-type')?.startsWith('image/jpeg')
      && bytes.length > 1000 && bytes[0] === 255 && bytes[1] === 216
    images.push({ path, status: response.status, bytes: bytes.length, ok })
  }
  return images
}

export function reconcile(kind, { sku, slot, prefix }, rows, users) {
  const order = kind === 'orders'
  const limit = order ? inventory : capacity
  const success = rows.filter(r => r.outcome === 'ok')
  const expected = success.map(r => prefix + r.vu + '\t' + users[r.vu - 1].memberId).sort()
  const actual = sql(order ? `SELECT q.request_id,o.member_id FROM ml_trade.order_main o
    JOIN ml_trade.order_request q USING(order_no) JOIN ml_trade.order_item i USING(order_no)
    JOIN ml_inventory.stock_reservation r ON r.order_no=o.order_no AND r.sku_id=i.sku_id AND r.store_id=o.store_id
    WHERE i.sku_id=${sku} AND i.qty=1 AND o.store_id=1 AND o.status='PENDING_AUDIT'
      AND r.quantity=1 AND r.status='RESERVED'`
    : `SELECT request_id,member_id FROM ml_store.appointment WHERE slot_id=${slot} AND store_id=1 AND status='BOOKED'`)
  const matched = actual.split(/\r?\n/).sort().join('\n') === expected.join('\n')
  const state = order ? sql(`SELECT qty,locked,qty-locked,
    (SELECT COALESCE(SUM(quantity),0) FROM ml_inventory.stock_reservation WHERE sku_id=${sku} AND status='RESERVED'),
    (SELECT COUNT(*) FROM ml_inventory.stock_log WHERE sku_id=${sku} AND biz_type='LOCK'),
    (SELECT COUNT(*) FROM ml_trade.order_item WHERE sku_id=${sku}),
    (SELECT COUNT(*) FROM ml_trade.order_request WHERE request_id LIKE '${prefix}%')
    FROM ml_inventory.inventory WHERE sku_id=${sku} AND store_id=1`)
    : sql(`SELECT capacity,booked,capacity-booked,
      (SELECT COUNT(*) FROM ml_store.appointment WHERE slot_id=${slot}),
      (SELECT COUNT(DISTINCT member_id) FROM ml_store.appointment WHERE slot_id=${slot} AND status IN ('BOOKED','ARRIVED'))
      FROM ml_store.schedule_slot WHERE id=${slot}`)
  const [total, occupied, remaining, ...counts] = state.split('\t').map(Number)
  const over = Math.max(0, -remaining, success.length-limit, occupied-limit, ...counts.map(n => n-limit))
  const pass = matched && total === limit && occupied === limit && remaining === 0 && success.length === limit
    && counts.every(n => n === limit) && rows.filter(r => r.outcome === (order ? 'soldOut' : 'full')).length === 50-limit
  return { limit, total, occupied, remaining, matched, over, pass, ...(order
    ? { reserved: counts[0], lockLogs: counts[1], itemRows: counts[2], orderRequests: counts[3] }
    : { appointments: counts[0], uniqueActiveMembers: counts[1] }) }
}
