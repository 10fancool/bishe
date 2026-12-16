// Copied beside a fresh, private fixture by run.mjs. No configurable remote target.
import http from 'k6/http'
import exec from 'k6/execution'
import { sleep } from 'k6'
import { Trend } from 'k6/metrics'

const cfg = JSON.parse(open('./fixture.json'))
const sample = new Trend('ml_response_ms', true)
const base = 'http://127.0.0.1:18100/api'
export const options = {
  scenarios: { burst: { executor: 'per-vu-iterations', vus: 50, iterations: cfg.iterations, maxDuration: '2m' } },
  maxRedirects: 0
}

function classify(res, user) {
  if (res.status !== 200) return ['error', -1]
  let reply
  try { reply = res.json() } catch { return ['error', -2] }
  const { code, msg, data } = reply || {}
  if (cfg.kind === 'orders' && code === 409 && msg === '库存不足或预占数量不一致') return ['soldOut', code]
  // This service returns HTTP 200 and application code 500 for this exact business refusal.
  if (cfg.kind === 'slots' && code === 500 && msg === '该时段已约满，请换个时间') return ['full', code]
  if (code !== 0 || !data) return ['error', code ?? -3]
  let ok = false
  if (cfg.kind === 'products' || cfg.kind === 'stock') {
    const skus = cfg.kind === 'stock' ? data : data.list?.flatMap(p => p.skus)
    const state = s => cfg.kind === 'stock' ? s.state : s.stockState
    ok = Array.isArray(skus) && skus.some(s => s.skuId === cfg.sku && state(s) === 'IN_STOCK')
      && skus.every(s => ['IN_STOCK', 'LOW', 'OUT'].includes(state(s)) && !('qty' in s) && !('locked' in s))
  } else if (data.memberId === user.memberId && data.storeId === 1) {
    ok = cfg.kind === 'orders'
      ? data.status === 'PENDING_AUDIT' && !!data.orderNo
      : data.status === 'BOOKED' && data.slotId === cfg.slot && !!data.id
  }
  return [ok ? 'ok' : 'error', code]
}

export default function () {
  const user = cfg.users[__VU - 1]
  const params = { headers: { 'Content-Type': 'application/json' }, timeout: '30s' }
  let body
  if (cfg.kind === 'stock') {
    body = { storeId: 1, skuIds: [cfg.sku] }
  } else if (cfg.kind !== 'products') {
    params.headers.Authorization = 'Bearer ' + user.token
    body = { memberId: user.memberId, storeId: 1, requestId: cfg.prefix + __VU }
    if (cfg.kind === 'orders') body.items = [{ skuId: cfg.sku, qty: 1 }]
    else body = { ...body, optometristId: 1, slotId: cfg.slot }
  }
  const payload = body ? JSON.stringify(body) : null
  const delay = exec.scenario.startTime + 400 - Date.now()
  if (__ITER === 0 && delay > 0) sleep(delay / 1000)
  const t0 = Date.now()
  const res = http.request(body ? 'POST' : 'GET', base + cfg.path, payload, params)
  const t1 = Date.now()
  const [outcome, code] = classify(res, user)
  sample.add(res.timings.duration, {
    vu: String(__VU), seq: String(__ITER), start: String(t0), end: String(t1),
    http: String(res.status), code: String(code), outcome
  })
}
