import { test } from 'node:test'
import assert from 'node:assert/strict'
import axios from 'axios'
import { setTimeout as pause } from 'node:timers/promises'
import { createApi, saveSession, loadSession, clearSession, onUnauthorized } from '@ml/api'
import { todayText, bookingDay, slotStarted, rxBlockReason, paymentSeconds, orderHint } from '@ml/shared'
import { useReportPeriod } from '../apps/admin/src/reportPeriod.js'

function storage() {
  const map = new Map()
  return { getItem: key => map.get(key) ?? null, setItem: (key, value) => map.set(key, value), removeItem: key => map.delete(key) }
}
for (const name of ['localStorage', 'sessionStorage']) Object.defineProperty(globalThis, name, { value: storage() })
const response = (config, data, code = 0, msg = '') => ({ config, data: { code, msg, data } })
const login = (scope, userId = 1) => saveSession(scope, { userId, sessionId: 's' + userId, token: 'old', refreshToken: scope + userId })
function fail(config, status, msg) {
  throw Object.assign(new Error(msg), { config, response: { status, data: { code: status, msg } } })
}

test('并发 HTTP 与业务 401、迟到响应和重放 409 仅刷新一次且保持登录', async () => {
  login('customer')
  let refresh = 0
  let writes = 0
  axios.defaults.adapter = async config => {
    if (config.url.endsWith('/refresh')) {
      refresh++
      await pause(10)
      return response(config, { token: 'new', refreshToken: 'rotated' })
    }
    if (config.url === '/write') writes++
    if (config.headers.Authorization === 'Bearer old') {
      if (config.url === '/late') await pause(50)
      if (config.url === '/write') fail(config, 401, 'expired')
      return response(config, null, 401)
    }
    if (config.url === '/write') fail(config, 409, '版本冲突')
    return response(config, config.headers.Authorization)
  }
  const http = createApi('customer').http
  const result = await Promise.allSettled([http.post('/write', { draft: 42 }), http.get('/read'), http.get('/late')])
  assert.equal(result[0].reason.code, 409)
  assert.deepEqual(result.slice(1).map(r => r.value), ['Bearer new', 'Bearer new'])
  assert.equal(refresh, 1)
  assert.equal(writes, 2)
  assert.equal(loadSession('customer').refreshToken, 'rotated')
})

test('刷新 503 保留登录，失效时只复位对应应用一次', async () => {
  let resets = 0
  let status = 503
  login('console')
  onUnauthorized('console', () => resets++)
  axios.defaults.adapter = async config => {
    if (config.url.endsWith('/refresh')) fail(config, status, '刷新失败')
    return response(config, null, 401)
  }
  const api = createApi('console')
  await assert.rejects(api.auth.me(), { code: 503 })
  assert.ok(loadSession('console'))
  status = 401
  await Promise.allSettled([api.auth.me(), api.auth.me()])
  assert.equal(resets, 1)
  assert.equal(loadSession('console'), null)
  assert.equal(loadSession('customer').token, 'new')
})

test('刷新过程中退出不会恢复旧用户', async () => {
  login('admin')
  axios.defaults.adapter = async config => {
    if (!config.url.endsWith('/refresh')) return response(config, null, 401)
    clearSession('admin')
    return response(config, { token: 'stale' })
  }
  await assert.rejects(createApi('admin').auth.me(), { code: 409 })
  assert.equal(loadSession('admin'), null)
})

test('已受理与普通 503 分流，均不自动重放', async () => {
  let calls = 0
  axios.defaults.adapter = async config => {
    if (++calls === 1) fail(config, 503, '操作已受理，正在核对库存')
    return response(config, null, 503, '处方校验服务暂不可用')
  }
  const api = createApi('customer')
  await assert.rejects(api.order.pay('a'), { accepted: true, code: 503 })
  await assert.rejects(api.order.pay('b'), { accepted: false, code: 503 })
  assert.equal(calls, 2)
})

test('请求号跨刷新复用，成功、会员、门店、商品和经办人变更后更新', async () => {
  login('console')
  const ids = []
  axios.defaults.adapter = async config => {
    ids.push(JSON.parse(config.data).requestId)
    return response(config, {}, ids.length === 2 ? 0 : 409)
  }
  const payload = { memberId: 3, storeId: 2, items: [{ skuId: 5, qty: 1 }] }
  const send = () => createApi('console').order.create(payload)
  const conflict = () => assert.rejects(send(), { code: 409 })
  await conflict()
  await send()
  await conflict()
  payload.memberId++
  await conflict()
  payload.storeId++
  await conflict()
  payload.items[0].qty++
  await conflict()
  login('console', 2)
  await conflict()
  assert.equal(ids[0], ids[1])
  assert.equal(new Set(ids).size, 6)
  assert.ok(ids.every(id => id.length <= 64))
})

test('上海跨日、跳转日期、时段边界和处方有效期', () => {
  const now = Date.parse('2026-12-14T16:00:00Z')
  assert.equal(todayText(0, now), '2026-12-15')
  assert.equal(todayText(1, now), '2026-12-16')
  for (const day of ['2026-12-14', '2027-02-29', null]) assert.equal(bookingDay(day, now), '2026-12-15')
  assert.equal(bookingDay('2026-12-22', now), '2026-12-22')
  assert.ok(slotStarted('2026-12-15', '00:00', now))
  assert.ok(!slotStarted('2026-12-15', '00:01', now))
  for (const rx of [{ superseded: true }, { reviewStatus: 'REJECTED' }, { formStatus: 'DRAFT' }, { reviewStatus: 'PENDING' }, { validUntil: '2026-12-14' }]) {
    assert.ok(rxBlockReason(rx, todayText(0, now)))
  }
  assert.equal(rxBlockReason({ validUntil: '2026-12-15', reviewStatus: 'APPROVED' }, todayText(0, now)), '')
})

test('截止时间以服务端为准，支付或退款处理中优先显示', () => {
  const now = Date.parse('2026-12-14T16:00Z')
  const o = { status: 'PENDING_PAY', payDeadline: '2026-12-15 00:02:01' }
  assert.equal(paymentSeconds(o, now), 121)
  assert.equal(paymentSeconds(o, now + 121000), 0)
  assert.equal(paymentSeconds({}), null)
  assert.match(orderHint(o, now), /2:01/)
  assert.match(orderHint({ ...o, pendingAction: 'PAY' }, now), /已受理/)
  assert.match(orderHint({ ...o, pendingAction: 'REFUND' }, now), /正在办理/)
})

test('报表按自然日计算日均，空白日期计入分母', () => {
  const { days, daily } = useReportPeriod({ value: { dateFrom: '2024-02-28', dateTo: '2024-03-01', daily: [{ day: '2024-03-01' }, { day: '2024-02-28' }] } })
  assert.equal(days.value, 3)
  assert.equal(daily.value[0].day, '2024-02-28')
})

test('人工库存操作超时后先核对业务号，已有流水时不再出库', async () => {
  login('console')
  let no
  let writes = 0
  axios.defaults.adapter = async config => {
    if (config.method === 'get') {
      assert.equal(config.params.bizNo, no)
      return response(config, { list: [{ bizNo: no }] })
    }
    writes++
    no = JSON.parse(config.data).bizNo
    throw new Error('timeout')
  }
  const payload = { storeId: 1, skuId: 6, qty: 2, reason: 'fixture' }
  await assert.rejects(createApi('console').inventory.outbound(payload), /timeout/)
  assert.ok(no && no.length <= 64)
  await createApi('console').inventory.outbound(payload)
  assert.equal(writes, 1)
})

test('同一笔预约并发点击只提交一次，失败后沿用请求号', async () => {
  login('customer')
  const ids = []
  axios.defaults.adapter = async config => {
    ids.push(JSON.parse(config.data).requestId)
    return response(config, {}, ids.length === 1 ? 409 : 0)
  }
  const api = createApi('customer')
  const book = () => api.appointment.create({ slotId: 9, memberId: 8 })
  const pair = await Promise.allSettled([book(), book()])
  assert.deepEqual(pair.map(r => r.reason.code), [409, 429])
  await book()
  assert.equal(ids.length, 2)
  assert.equal(ids[0], ids[1])
})
