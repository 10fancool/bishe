// Invoked only by the isolated phase1 runner. Serve production assets from memory
// and forward API requests exclusively to its disposable loopback gateway.
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { resolve, sep } from 'node:path'
import { todayText } from '../../frontend-v2/packages/shared/src/index.js'

export async function verifyFrontend({ sql, post, get, request, username, password, members, sku, rx, tokens }) {
  assert.equal(resolve(sql('SELECT @@datadir')), resolve(process.env.ML_TEST_DATADIR))
  assert.equal(sql('SELECT @@port'), '33759')
  const load = createRequire(import.meta.url)
  const { chromium } = load(load.resolve('playwright-core', {
    paths: [resolve(import.meta.dirname, '../../frontend-v2'),
      resolve(import.meta.dirname, '../../.tools/browser')]
  }))
  const customer = 'CONSUMER', manager = 'STORE_MGR', ops = 'HQ_OPS'
  const login = role => post(null, '/user/login', { username: username(role), password })
  const createUser = (name, role, member) => {
    sql("INSERT INTO ml_user.sys_user(username,password,real_name,store_id,member_id,status) VALUES ('" +
      username(name) + "','" + password + "','phase2',null," + member + ",1); " +
      "INSERT INTO ml_user.sys_user_role(user_id,role_id) SELECT LAST_INSERT_ID(),id FROM ml_user.sys_role WHERE code='" + role + "'")
  }
  createUser(ops, ops, null)
  createUser('other', customer, members + 1)
  const hq = await login(ops)
  tokens.set(ops, hq.token)
  tokens.set('other', (await login('other')).token)
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  const errors = []
  const widths = []
  const origin = 'http://127.0.0.1:18100'
  let last
  async function app(scope, user) {
    const context = await browser.newContext({ viewport: { width: 390, height: 844 }, timezoneId: 'America/Los_Angeles' })
    const page = await context.newPage()
    page.setDefaultTimeout(8000)
    page.on('pageerror', e => errors.push(scope + ' ' + e.message))
    page.on('console', message => {
      if (/Failed to resolve (component|directive)|not imported|not registered/.test(message.text())) {
        errors.push(scope + ' ' + message.text().slice(0, 120))
      }
    })
    const root = resolve('frontend-v2/apps', scope, 'dist')
    await page.route('**/*', async route => {
      const url = new URL(route.request().url())
      if (url.origin !== origin) return route.abort()
      if (url.pathname.startsWith('/api/')) return route.continue()
      const path = resolve(root, url.pathname.startsWith('/assets/') ? url.pathname.slice(1) : 'index.html')
      assert.ok(path.startsWith(root + sep))
      await route.fulfill({ path })
    })
    await page.addInitScript(({ scope, user, sku }) => {
      if (sessionStorage.getItem('ready')) return
      localStorage.setItem('ml.' + scope + '.token', user.token)
      localStorage.setItem('ml.' + scope + '.user', JSON.stringify(user))
      if (scope === 'customer') {
        localStorage.setItem('ml.customer.store', '1')
        localStorage.setItem('ml.customer.cart', JSON.stringify([{ skuId: sku, storeId: 1, skuName: 'fixture', qty: 1, price: 100 }]))
      }
      sessionStorage.setItem('ready', '1')
    }, { scope, user, sku })
    return page
  }
  async function visit(page, path, label) {
    last = page
    await page.goto(origin + path)
    await page.getByText(label).first().waitFor()
    await page.waitForTimeout(300)
    const width = await page.evaluate(() => document.documentElement.scrollWidth)
    if (width > 392) widths.push([path, width])
  }
  try {
    const client = await app('customer', await login(customer))
    const store = await app('console', await login(manager))
    const admin = await app('admin', hq)
    await visit(admin, '/home', '积分抵扣')
    await admin.locator('.chart canvas').nth(3).waitFor()
    await admin.getByText('补偿任务', { exact: true }).click()
    await admin.getByText('暂无未完成任务').waitFor()
    const tasks = '**/api/trade/compensations?afterId=0'
    await admin.route(tasks, route => route.fulfill({ json: { code: 0, data: [
      { id: 91, orderNo: 'mock-A', taskType: 'PAY', status: 'MANUAL' },
      { id: 92, orderNo: 'mock-B', taskType: 'REFUND', status: 'PENDING' }
    ] } }))
    const drawer = admin.locator('.el-drawer')
    await drawer.getByRole('button', { name: '刷新列表' }).click()
    await drawer.getByRole('button', { name: '人工重试' }).click()
    const prompt = admin.locator('.el-message-box')
    assert.match(await prompt.innerText(), /mock-A.*PAY.*MANUAL/s)
    await prompt.getByRole('button', { name: '取消' }).click()
    await admin.unroute(tasks)
    console.log('PASS manual retry confirmation includes order, type and status, no live retry')
    await visit(admin, '/report', '区间门店实付营收')
    await visit(store, '/inventory', '其中历史待核对')
    await visit(store, '/appointments', '刷新会员')
    await visit(store, '/orders', '退款审核')
    await visit(store, '/optometry', '保存草稿')
    console.log('PASS HQ dashboard / report / task list and manager inventory, bookings, orders, optometry')
    const day = todayText(420)
    const slot = Number(sql("INSERT INTO ml_store.schedule_slot(store_id,optometrist_id,work_date,start_time,end_time,capacity,status) VALUES (1,1,'" + day + "','15:07','15:37',1,1); SELECT LAST_INSERT_ID()"))
    await visit(client, '/home', '当日可约号源')
    await client.getByRole('button', { name: '预约验光', exact: true }).first().click()
    await client.waitForURL('**/booking?**')
    assert.equal(new URL(client.url()).searchParams.get('date'), todayText(1))
    assert.equal(new URL(client.url()).searchParams.get('storeId'), '1')
    await visit(client, '/booking?storeId=1&date=' + todayText(421), '暂无可预约时段')
    const pattern = '**/api/store/public/availability**'
    await client.route(pattern, route => route.abort())
    await client.reload()
    await client.getByText('Network Error').first().waitFor()
    await client.unroute(pattern)
    await visit(client, '/booking?storeId=1&date=' + day, '约最早号源')
    await client.locator('#store-1 .slot').filter({ hasText: '15:07' }).click()
    await client.getByText('预约成功').first().waitFor()
    await client.reload()
    await client.getByText('暂无可预约时段').first().waitFor()
    const booking = (await get(customer, '/store/appointments/my?memberId=' + members)).find(r => r.slotId === slot)
    assert.ok(booking)
    assert.notEqual((await request(manager, '/store/appointments/' + booking.id + '/checkin')).code, 0)
    console.log('PASS Shanghai date, navigation, no slots, network failure, booking, reload and non-same-day checkin denied')
    // Move only this fixture into today's appointment queue for the check-in path.
    sql('UPDATE ml_store.appointment SET appoint_date=CURDATE() WHERE id=' + booking.id)
    await post(manager, '/store/appointments/' + booking.id + '/checkin')
    await post(manager, '/store/appointments/' + booking.id + '/finish')
    console.log('PASS same-day checkin and visit completion')
    const correction = await post(manager, '/store/optometry/' + rx + '/correct?reason=fixture', {
      memberId: members, storeId: 1, examDate: todayText(), odSph: -2, osSph: -2, odCyl: 0, osCyl: 0, pd: 62, examType: 'COMPUTER'
    })
    if (correction.reviewStatus === 'PENDING') await post('SYS_ADMIN', '/store/optometry/' + correction.id + '/review?pass=true')
    assert.ok((await get(customer, '/store/optometry/mine')).some(r => r.id === rx && r.superseded))
    await visit(client, '/report', '历次验光')
    const frameOnly = await app('customer', await login('other'))
    try {
      await visit(frameOnly, '/checkout', '确认订单')
      const submit = frameOnly.getByRole('button', { name: /^提交订单/ })
      await submit.waitFor()
      await frameOnly.waitForFunction(() => [...document.querySelectorAll('button')]
        .some(button => button.textContent.trim().startsWith('提交订单') && !button.disabled))
      assert.equal(await frameOnly.getByRole('heading', { name: '绑定处方' }).count(), 0)
      const store2 = (await get(customer, '/store/public/stores')).find(store => store.id !== 1)
      assert.ok(store2)
      await frameOnly.route('**/api/inventory/availability?*', async route => {
        if (new URL(route.request().url()).searchParams.get('storeId') !== String(store2.id)) return route.continue()
        return route.fulfill({ json: { code: 0, data: [{ skuId: sku, available: 0 }] } })
      })
      await frameOnly.locator('.wrap .el-select').first().click()
      await frameOnly.locator('.el-select-dropdown__item:visible').filter({ hasText: store2.name }).click()
      await frameOnly.getByRole('status').filter({ hasText: '仅剩 0 件' }).waitFor()
      assert.equal(await submit.isDisabled(), true)
    } finally {
      await frameOnly.context().close()
    }
    await visit(client, '/checkout', '确认订单')
    await client.getByText(/^定制片/).first().click()
    await client.getByText('已有更正版本', { exact: false }).first().waitFor()
    await client.getByRole('button', { name: /提交订单/ }).click()
    await client.locator('.el-message-box').getByRole('button', { name: '提交订单' }).click()
    await client.getByText('订单已提交，等待门店审核').waitFor()
    const no = client.url().split('/').pop()
    const path = '/trade/orders/' + no
    assert.equal((await get(customer, path)).order.prescriptionId, correction.id)
    assert.equal((await request('other', path, null, 'GET')).code, 403)
    assert.equal((await request('SALES', path, null, 'GET')).code, 403)
    await post('SYS_ADMIN', path + '/audit?pass=true')
    await client.reload()
    await client.getByText('剩余支付时间').waitFor()
    // Simulate an accepted 503 without posting a second payment to the server.
    const endpoint = origin + '/api' + path
    const current = await get(customer, path)
    let polls = 0
    let writes = 0
    await client.route(endpoint + '/pay', route => {
      writes++
      return route.fulfill({ status: 503, json: { code: 503, msg: '操作已受理，正在核对库存' } })
    })
    await client.route(endpoint, route => {
      polls++
      current.order.pendingAction = 'PAY'
      return route.fulfill({ json: { code: 0, data: current } })
    })
    await client.getByRole('button', { name: /立即支付/ }).click()
    await client.locator('.el-message-box').getByRole('button', { name: '确认支付' }).click()
    await client.getByText('支付已受理').waitFor()
    assert.equal(await client.getByRole('button', { name: /立即支付|取消订单/ }).count(), 0)
    await client.waitForTimeout(5500)
    assert.ok(polls >= 2)
    assert.equal(writes, 1)
    await client.locator('a.back').click()
    await client.waitForURL(origin + '/orders')
    const stopped = polls
    await client.waitForTimeout(5500)
    assert.equal(polls, stopped)
    await client.unroute(endpoint)
    await client.unroute(endpoint + '/pay')
    await visit(client, '/orders/' + no, '剩余支付时间')
    console.log('PASS accepted 503, single payment attempt, refresh and polling stopped after navigation')
    await client.getByRole('button', { name: /立即支付/ }).click()
    await client.locator('.el-message-box').getByRole('button', { name: '确认支付' }).click()
    await client.getByText('待加工', { exact: true }).first().waitFor()
    await visit(client, '/orders', no)
    console.log('PASS corrected prescription, checkout, access scopes, approval, payment deadline and payment')
    await visit(store, '/lab', no)
    await store.locator('tr').filter({ hasText: no }).getByText('详情').click()
    await store.getByRole('button', { name: '推进下一道' }).click()
    await store.getByText('已完成「').first().waitFor()
    const lab = (await get(manager, '/trade/lab/by-order/' + no))[0]
    const advance = () => post(manager, '/trade/lab/' + lab.labNo + '/advance')
    await advance()
    await advance()
    await post(manager, '/trade/lab/' + lab.labNo + '/fail?reason=rework')
    for (let i = 0; i < 6; i++) await advance()
    const pickup = (await get(customer, path)).order
    await post(manager, path + '/pickup?code=' + pickup.pickupCode)
    await post(customer, path + '/refund-request', { type: 'RETURN', reason: 'fixture' })
    await post(manager, path + '/refund/review?pass=true')
    await visit(client, '/orders/' + no, '退款已完成')
    console.log('PASS lab, QC rework, pickup, return and final refund display')
    const { verifyAgent } = await import('./phase3.mjs')
    await verifyAgent({ sql, post, client, visit, members, no, sku, rx, correction })
    const { verifyBusiness } = await import('./phase3-business.mjs')
    await verifyBusiness({ sql, post, get, request, members, sku, rx, correction, client, store, visit })
    const { verifyAssistantUI } = await import('./phase3.mjs')
    await verifyAssistantUI({ client, visit, other: await login('other'), no, rx, correction })
    assert.deepEqual(errors, [])
    assert.deepEqual(widths, [])
    for (const width of [375, 390, 430]) {
      await client.setViewportSize({ width, height: 844 })
      for (const path of ['/home', '/shop', '/booking', '/orders']) {
        await client.goto(origin + path)
        await client.getByRole('navigation', { name: '顾客端导航' }).waitFor()
        assert.ok(await client.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), path + ' at ' + width)
      }
    }
    console.log('PASS no uncaught browser errors or document overflow at 390px')
  } catch (e) {
    console.error('Failed route', last && new URL(last.url()).pathname.split('/')[1], errors, widths)
    throw e
  } finally { await browser.close() }
}
