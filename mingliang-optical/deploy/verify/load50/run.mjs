// Start with run-phase1.ps1 -Load50. This file never accepts an arbitrary database or API URL.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { copyFileSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { accounts, endpoints, fixtures, warmup, verifyInstance, reconcile } from './fixtures.mjs'
import { csvColumns, parseK6, summarize } from './metrics.mjs'

const root = resolve(import.meta.dirname, '../../..')
const k6 = resolve(process.env.ML_K6_PATH ||
  join(root, '../.tools/phase4-k6-1.0.0/k6-v1.0.0-windows-amd64/k6.exe'))
const sha = file => createHash('sha256').update(readFileSync(file)).digest('hex')
const binary = sha(k6)
assert.equal(binary, 'f73f032a1b9db71a35ddcf4181f9a71752919f1e4518b400e7103b943a134499', 'Expected official k6 v1.0.0 windows-amd64')
const work = join(verifyInstance(), 'load50')
mkdirSync(work)
copyFileSync(join(import.meta.dirname, 'profile.js'), join(work, 'profile.js'))
writeFileSync(join(work, 'k6.json'), '{}')
const { SystemRoot, TEMP, USERPROFILE, Path } = process.env
const k6Options = { cwd: work, windowsHide: true, encoding: 'utf8', timeout: 160000, maxBuffer: 32 * 1024 * 1024,
  env: { SystemRoot, TEMP, USERPROFILE, Path, NO_PROXY: '*', K6_NO_USAGE_REPORT: 'true' } }
const started = new Date().toISOString()
const report = {
  started, environment: 'loopback synthetic only', gateway: '127.0.0.1:18100', mysql: '127.0.0.1:33759',
  schema: [50,51,52], vus: 50, users: 50, node: process.version,
  k6: execFileSync(k6, ['version'], k6Options).trim(), k6Sha256: binary,
  jarSha256: Object.fromEntries(['gateway','user','store','trade','inventory','agent'].map(svc =>
    [svc, sha(join(root, `backend/ml-${svc}/target/ml-${svc}.jar`))])),
  profileSha256: sha(join(work, 'profile.js')), endpoints, scenarios: {}, rounds: []
}

const output = join(root, 'evidence', 'load50-' + started.replace(/[-:.]/g, ''))
mkdirSync(output)
console.log('Evidence:', output)
const users = await accounts()
console.log('PASS isolated accounts')
const rounds = [1,2,3,4,5].map(fixtures)
report.seedImages = await warmup(users[0])
const samples = []
function run(kind, round, iterations) {
  verifyInstance()
  const cfg = { ...round, kind, iterations, users, path: endpoints[kind] }
  const privateFile = join(work, 'fixture.json')
  writeFileSync(privateFile, JSON.stringify(cfg), { flag: 'wx' })
  let stream
  try {
    stream = execFileSync(k6, ['run', '--no-usage-report', '--address=', '--config=k6.json', '--include-system-env-vars=false',
      '--no-color', '--no-summary', '--quiet', '--out', 'json', 'profile.js'], k6Options)
  } finally {
    rmSync(privateFile)
  }
  const rows = parseK6(stream, kind, round.wave, iterations)
  samples.push(...rows)
  const metrics = summarize(rows)
  const db = iterations === 1 ? reconcile(kind, round, rows, users) : null
  report.rounds.push({ kind, wave: round.wave, ...metrics, db })
  console.log(kind, round.wave, 'peak', metrics.peakInFlight, 'ok', metrics.success,
    'expected refusals', metrics.rejected, 'errors', metrics.unexpected, 'reconciled', db?.pass ?? 'n/a')
}
for (const kind of Object.keys(endpoints)) {
  if (kind === 'orders' || kind === 'slots') {
    for (const round of rounds) run(kind, round, 1)
  } else run(kind, rounds[0], 10)
  report.scenarios[kind] = summarize(samples.filter(s => s.kind === kind))
}
report.end = new Date().toISOString()
for (const [kind, name] of [['orders','oversold'], ['slots','overbooked']]) {
  report[name] = report.rounds.filter(r => r.kind === kind).reduce((n, r) => n + r.db.over, 0)
}
report.pass = report.seedImages.every(i => i.ok)
  && report.rounds.every(r => r.unexpected === 0 && (r.db?.pass ?? true))
  && Object.values(report.scenarios).every(r => r.peakInFlight === 50)
const csv = join(output, 'samples.csv')
writeFileSync(csv, [csvColumns.join(','), ...samples.map(row => csvColumns.map(c => row[c]).join(','))].join('\n') + '\n')
report.csvSha256 = sha(csv)
writeFileSync(join(output, 'summary.json'), JSON.stringify(report, null, 2) + '\n')
console.table(report.scenarios, ['requests','peakInFlight','p95Ms','tps','successTps','success','rejected','errorPct','nonSuccessPct'])
if (!report.pass) process.exitCode = 1
