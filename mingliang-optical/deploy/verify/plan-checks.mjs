// Only run from run-phase1.ps1 -PlanChecks. No shared browser profile or external network requests.
import assert from 'node:assert/strict'
import { createHash, randomBytes } from 'node:crypto'
import { readFileSync, writeFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { join, resolve, sep } from 'node:path'
import { api, endpoints, isolatedSql, verifyInstance } from './load50/fixtures.mjs'

const work = verifyInstance()
const root = resolve(import.meta.dirname, '../..')
const state = join(work, 'plan-checks.json')
const outage = process.argv[2] === 'fallback'
assert.ok(['ready', 'fallback'].includes(process.argv[2]))
const read = f => JSON.parse(readFileSync(f, 'utf8'))
const result = outage ? read(state) : {
  started: new Date().toISOString(), environment: 'synthetic, 127.0.0.1:33759 / 18100-18105',
  schemaChecks: read(join(work, 'plan-gate.json')), assets: {}, widths: []
}
const origin = 'http://127.0.0.1:18100'
const load = createRequire(import.meta.url)
const { chromium } = load(load.resolve('playwright-core', {
  paths: [resolve(root, 'frontend-v2'), resolve(root, '../.tools/browser'), root]
}))
const browser = await chromium.launch({ channel: 'chrome', headless: true, args: ['--disable-background-networking'] })
const errors = []
async function pageFor(scope, login) {
  const base = process.env.ML_PLAN_DIST && scope !== 'admin'
    ? resolve(process.env.ML_PLAN_DIST, scope) : resolve(root, 'frontend-v2/apps', scope, 'dist')
  assert.ok(base.startsWith(join(root, 'frontend-v2') + sep))
  result.assets[scope] = createHash('sha256').update(readFileSync(join(base, 'index.html'))).digest('hex')
  const page = await browser.newPage({ viewport: { width: 1366, height: 768 }, serviceWorkers: 'block' })
  page.setDefaultTimeout(9000)
  page.on('pageerror', error => errors.push(error.name))
  await page.route('**/*', async route => {
    const url = new URL(route.request().url())
    if (url.origin !== origin) return route.abort()
    if (url.pathname.startsWith('/api/')) return route.continue()
    const path = resolve(base, url.pathname.startsWith('/assets/') ? url.pathname.slice(1) : 'index.html')
    assert.ok(path.startsWith(base + sep))
    await route.fulfill({ path })
  })
  await page.addInitScript(({ scope, login }) => {
    if (login) {
      localStorage.setItem('ml.' + scope + '.token', login.token)
      localStorage.setItem('ml.' + scope + '.user', JSON.stringify(login))
    }
    localStorage.setItem('ml.customer.store', '1')
  }, { scope, login })
  return page
}
async function width(page) {
  await page.evaluate(() => document.fonts.ready.then(() => true))
  const sizes = await page.evaluate(() => ({
    path: location.pathname, width: innerWidth, height: innerHeight, scrollWidth: document.documentElement.scrollWidth
  }))
  assert.ok(sizes.scrollWidth <= sizes.width + 1, JSON.stringify(sizes))
  result.widths.push(sizes)
}
async function chart(page) {
  const trend = page.locator('.rx-trend')
  await trend.getByRole('img', { name: '右眼等效球镜趋势' }).waitFor()
  assert.equal(await trend.locator('circle').count(), 2)
  await trend.getByText('-1.00 D/年', { exact: true }).waitFor()
  await trend.getByText(/2026-01-24/).waitFor()
  await page.locator('.el-radio-button').filter({ hasText: '左眼 OS' }).first().click()
  await trend.getByText('+0.25 D/年', { exact: true }).waitFor()
  await width(page)
  await page.setViewportSize({ width: 390, height: 844 })
  await width(page)
  await page.setViewportSize({ width: 1366, height: 768 })
}
async function checkPages() {
  const prefix = 'trend' + randomBytes(4).toString('hex')
  const password = randomBytes(16).toString('hex')
  const member = isolatedSql(`INSERT INTO ml_user.member(name,phone,store_id,points) VALUES
    ('TrendAlpha','${prefix}a',1,0),('TrendBeta','${prefix}b',1,0);SELECT LAST_INSERT_ID()`)
  assert.match(member, /^\d+$/)
  isolatedSql(`INSERT INTO ml_store.optometry_record
    (record_no,member_id,store_id,optometrist_id,exam_date,od_sph,od_cyl,os_sph,review_status,form_status)
    VALUES ('${prefix}1',${member},1,1,'2024-02-29',-2,-1,0,'NOT_REQUIRED','SUBMITTED'),
           ('${prefix}2',${member},1,1,'2025-02-28',-3,-1,0.25,'APPROVED','SUBMITTED'),
           ('${prefix}3',${member},1,1,'2025-04-30',-5,0,1,'REJECTED','SUBMITTED')`)
  async function login(role, store, id) {
    const username = prefix + role
    isolatedSql(`INSERT INTO ml_user.sys_user(username,password,real_name,store_id,member_id,status)
      VALUES ('${username}','${password}','test',${store},${id},1);
      INSERT INTO ml_user.sys_user_role(user_id,role_id) SELECT LAST_INSERT_ID(),id FROM ml_user.sys_role WHERE code='${role}'`)
    return api('/user/login', { username, password })
  }
  const client = await login('CONSUMER', 1, member)
  const customer = await pageFor('customer', client)
  await customer.goto(origin + '/report')
  await chart(customer)
  console.log('PASS customer trend')
  const store = await pageFor('console', await login('STORE_MGR', 1, null))
  await store.goto(origin + '/optometry')
  const field = store.locator('.member-row .el-select input').first()
  async function select(name) {
    await field.click()
    await field.fill(name)
    await store.locator('.el-select-dropdown__item:visible').filter({ hasText: name }).first().click()
  }
  await select('TrendAlpha')
  await chart(store)
  await select('TrendBeta')
  await store.getByText('该会员还没有已提交的处方').waitFor()
  assert.equal(await store.locator('.rx-trend').count(), 0)
  result.trends = { eyes: ['OD','OS'], visiblePoints: 2, rejectedExcluded: true, clearedOnSwitch: true }
  console.log('PASS store trend and member switch')
  // The clean bootstrap has no orders. Use an actual consumer order to render the table.
  const trace = randomBytes(8).toString('hex')
  const placed = await fetch(origin + '/api' + endpoints.orders, {
    method: 'POST', redirect: 'error', signal: AbortSignal.timeout(15000),
    headers: { 'content-type': 'application/json', authorization: 'Bearer ' + client.token, 'X-Trace-Id': trace },
    body: JSON.stringify({ memberId: +member, storeId: 1, requestId: prefix, items: [{ skuId: 2, qty: 1 }] })
  })
  assert.equal((await placed.json()).code, 0)
  assert.ok(placed.headers.get('x-trace-id')?.split(',').every(id => id.trim() === trace))
  const audit = isolatedSql(`SELECT COUNT(*) FROM ml_user.audit_log WHERE action='ORDER_CREATE'
    AND trace_id='${trace}' AND ip IS NOT NULL AND ip<>''`)
  assert.equal(audit, '1')
  result.orderAuditIpAndTrace = true
  const admin = await pageFor('admin', await login('HQ_OPS', null, null))
  for (const [page, path] of [[store, '/orders'], [admin, '/members'], [admin, '/audit']]) {
    console.log('Checking', path)
    await page.goto(origin + path)
    await page.locator('.el-table').first().waitFor()
    assert.equal(new URL(page.url()).pathname, path)
    await width(page)
    console.log('PASS laptop width', path)
  }
}
try {
  result.chrome = browser.version()
  const products = await api(endpoints.products)
  const skus = products.list.flatMap(p => p.skus)
  assert.ok(skus.length > 0)
  if (!outage) {
    assert.ok(skus.every(s => ['IN_STOCK','LOW','OUT'].includes(s.stockState)))
    result.healthySkuCount = skus.length
    await checkPages()
    assert.deepEqual(errors, [])
    writeFileSync(state, JSON.stringify(result))
  } else {
    assert.equal(skus.length, result.healthySkuCount)
    assert.ok(skus.every(s => s.stockState === 'UNKNOWN'))
    const shop = await pageFor('customer', null)
    await shop.goto(origin + '/shop')
    await shop.locator('.stock').filter({ hasText: '到店确认' }).first().waitFor()
    await width(shop)
    const labels = await shop.locator('.stock').allTextContents()
    assert.ok(labels.length && labels.every(s => s.trim() === '到店确认'))
    assert.deepEqual(errors, [])
    const log = readFileSync(join(work, 'trade/java.log'), 'utf8')
    const fallbackLogged = log.includes('InventoryClientFallbackFactory')
      || log.includes('库存服务触发降级')
    const controllerLogged = log.includes('查询库存三态失败')
    result.outage = {
      stopped: 'isolated ml-inventory only', unknown: skus.length, shopLabels: labels.length,
      fallbackFactoryLogged: fallbackLogged,
      controllerDegradeLogged: controllerLogged,
      degradedLogged: fallbackLogged || controllerLogged
    }
    result.finished = new Date().toISOString()
    result.pageErrors = errors.length
    result.pass = result.outage.degradedLogged
    const output = join(root, 'evidence', 'plan-checks-' + result.started.replace(/[-:.]/g, '') + '.json')
    writeFileSync(output, JSON.stringify(result, null, 2) + '\n', { flag: 'wx' })
    console.log('Isolated inventory outage', result.outage, output)
    assert.ok(result.pass, 'UI was available but the inventory degradation was not logged')
  }
} finally {
  await browser.close()
}
