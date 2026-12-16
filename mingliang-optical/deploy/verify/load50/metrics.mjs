import assert from 'node:assert/strict'

export const csvColumns = ['kind', 'wave', 'vu', 'seq', 'start', 'end', 'durationMs', 'http', 'code', 'outcome']
const rounded = x => Math.round(x * 1000) / 1000

// Only count the active part of each burst. Processes, barriers and SQL checks are outside these windows.
export function summarize(samples) {
  const batches = Map.groupBy(samples, r => r.wave)
  const windows = Array.from(batches.values(), rows => {
    const events = rows.flatMap(r => [[r.start, 1], [r.end, -1]])
    events.sort((a, b) => a[0] - b[0] || a[1] - b[1])
    let concurrent = 0, peak = 0
    for (const [, delta] of events) {
      concurrent += delta
      peak = Math.max(peak, concurrent)
    }
    return { peak, ms: events.at(-1)[0] - events[0][0] }
  })
  const activeMs = windows.reduce((n, w) => n + w.ms, 0)
  assert.ok(activeMs > 0)
  const n = samples.length
  const count = f => samples.filter(f).length
  const success = count(r => r.outcome === 'ok')
  const rejected = count(r => r.outcome === 'soldOut' || r.outcome === 'full')
  const unexpected = n - success - rejected
  const times = samples.map(r => r.durationMs).sort((a, b) => a - b)
  const codes = {}
  for (const r of samples) {
    const key = [r.http, r.code, r.outcome].join('/')
    codes[key] = (codes[key] || 0) + 1
  }
  return {
    requests: n, peakInFlight: Math.max(...windows.map(w => w.peak)), activeMs,
    p95Ms: times[Math.ceil(n * 0.95) - 1], tps: rounded(1000 * n / activeMs),
    successTps: rounded(1000 * success / activeMs), success, rejected, unexpected,
    errorPct: rounded(100 * unexpected / n), nonSuccessPct: rounded(100 * (n - success) / n),
    httpErrorPct: rounded(100 * count(r => r.http !== 200) / n), codes
  }
}

export function parseK6(text, kind, wave, iterations) {
  const samples = []
  let requests = 0
  for (const line of text.trim().split(/\r?\n/)) {
    const { type, metric, data } = JSON.parse(line)
    if (type !== 'Point') continue
    if (metric === 'http_reqs') requests += data.value
    if (metric !== 'ml_response_ms') continue
    const { vu, seq, start, end, http, code, outcome } = data.tags
    assert.ok(['ok', 'soldOut', 'full', 'error'].includes(outcome))
    assert.ok([vu, seq, start, end, http, code, data.value].every(v => Number.isFinite(Number(v))))
    assert.ok(+vu >= 1 && +vu <= 50 && +seq >= 0 && +seq < iterations && +end >= +start)
    samples.push({ kind, wave, vu: +vu, seq: +seq, start: +start, end: +end,
      durationMs: rounded(data.value), http: +http, code: +code, outcome })
  }
  assert.equal(requests, 50 * iterations)
  assert.equal(samples.length, requests)
  assert.equal(new Set(samples.map(r => r.vu + ':' + r.seq)).size, requests)
  return samples
}
