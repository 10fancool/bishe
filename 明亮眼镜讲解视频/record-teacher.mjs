import { createRequire } from 'node:module'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const require = createRequire('C:/Users/fancool/Desktop/毕设/.tools/browser/package.json')
const { chromium } = require('playwright-core')
const workDir = path.dirname(fileURLToPath(import.meta.url))
const rawDir = path.join(workDir, 'raw-teacher')
fs.mkdirSync(rawDir, { recursive: true })

const browser = await chromium.launch({
  headless: true,
  executablePath: 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe'
})
const viewport = { width: 1600, height: 900 }
const timeline = []
const errors = []

function watch(page) {
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (message.type() === 'error') errors.push(message.text())
  })
}

async function loginState(port, placeholder, username) {
  const context = await browser.newContext({ viewport })
  const page = await context.newPage()
  watch(page)
  await page.goto(`http://127.0.0.1:${port}/login`, { waitUntil: 'domcontentloaded', timeout: 30000 })
  await page.locator(`input[placeholder="${placeholder}"]`).fill(username)
  await page.locator('input[type="password"]').fill('123456')
  await page.locator('.login-submit').click()
  await page.waitForURL(url => !url.pathname.includes('/login'), { timeout: 20000 })
  const state = await context.storageState()
  await context.close()
  return state
}

async function newRecordedPage(file, storageState) {
  const context = await browser.newContext({
    viewport,
    deviceScaleFactor: 1,
    storageState,
    recordVideo: { dir: rawDir, size: viewport }
  })
  const page = await context.newPage()
  watch(page)
  return { context, page, file, startedAt: Date.now(), marks: [] }
}

async function show(segment, url, chapter, captions, hold, scroll = false) {
  await segment.page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 })
  await segment.page.waitForTimeout(2200)
  const captionStart = Date.now()
  await segment.page.mouse.move(760, 310, { steps: 18 })
  await segment.page.waitForTimeout(900)
  if (scroll) {
    await segment.page.mouse.wheel(0, 430)
    await segment.page.waitForTimeout(1700)
    await segment.page.mouse.move(1040, 610, { steps: 16 })
    await segment.page.mouse.wheel(0, -430)
    await segment.page.waitForTimeout(900)
  } else {
    await segment.page.mouse.move(1120, 520, { steps: 16 })
    await segment.page.waitForTimeout(1000)
  }
  const remaining = hold - (Date.now() - captionStart)
  if (remaining > 0) await segment.page.waitForTimeout(remaining)
  segment.marks.push({
    chapter,
    captions,
    start: (captionStart - segment.startedAt) / 1000,
    end: (Date.now() - segment.startedAt) / 1000
  })
}

async function finishSegment(segment) {
  const video = segment.page.video()
  await segment.context.close()
  if (video) await video.saveAs(path.join(rawDir, segment.file))
  timeline.push({ file: segment.file, marks: segment.marks })
}

try {
  const customerState = await loginState(5181, 'customer01 或注册手机号', 'customer01')
  const customer = await newRecordedPage('01-customer.webm', customerState)
  await show(customer, 'http://127.0.0.1:5181/home', '01 顾客端｜首页', [
    '本系统面向顾客、门店工作人员和总部管理人员，将预约、验光、选购、加工和取镜连接为同一条业务流程。',
    '首先介绍顾客端，目前实现了预约验光、选购配镜、验光报告和订单查询等功能。'
  ], 17000)
  await show(customer, 'http://127.0.0.1:5181/booking', '01 顾客端｜预约验光', [
    '在预约验光页面，顾客可以查看已有预约，并选择预约日期和门店。页面同时展示门店位置，这里的门店和预约记录都是演示数据。'
  ], 13000, true)
  await show(customer, 'http://127.0.0.1:5181/shop', '01 顾客端｜选购配镜', [
    '选购页面展示镜架、镜片以及相关规格、价格和库存信息。顾客还可以结合取镜门店查看商品，为后续下单和门店加工提供数据基础。'
  ], 14000, true)
  await show(customer, 'http://127.0.0.1:5181/report', '01 顾客端｜验光报告', [
    '验光报告展示处方号、验光日期、双眼屈光参数和瞳距等信息。',
    '系统还通过趋势图呈现历史验光数据，方便顾客了解前后变化。'
  ], 15000, true)
  await finishSegment(customer)

  const storeState = await loginState(5182, '例如 manager01', 'manager01')
  const store = await newRecordedPage('02-store.webm', storeState)
  await show(store, 'http://127.0.0.1:5182/todo', '02 门店端｜今日待办', [
    '门店端主要供工作人员使用。今日待办集中展示待复核处方、预约、待加工和待取镜任务，方便工作人员安排当前工作。'
  ], 14000)
  await show(store, 'http://127.0.0.1:5182/optometry', '02 门店端｜验光管理', [
    '验光管理页面用于录入左右眼参数、瞳距、眼压和备注。',
    '系统还记录复核状态、草稿版本和更正关系，修改时不会直接覆盖原始验光记录。',
    '当处方命中高度近视、高散光或屈光参差规则时，验光单会进入店长复核。'
  ], 23000, true)
  await show(store, 'http://127.0.0.1:5182/orders', '02 门店端｜订单管理', [
    '订单按照待审核、待支付、待加工、加工中、质检包装、待取镜和已完成的顺序流转。',
    '只有待审核和待支付允许取消，质检包装阶段可以返回加工中，用于处理返工情况。'
  ], 20000, true)
  await finishSegment(store)

  const adminState = await loginState(5183, '例如 hq01', 'hq01')
  const admin = await newRecordedPage('03-admin.webm', adminState)
  await show(admin, 'http://127.0.0.1:5183/home', '03 总部端｜运营概览', [
    '总部端用于统一查看连锁门店的运营情况。概览页汇总营收、订单、客单价、门店对比和品类构成。',
    '页面中的金额、订单数量和门店数据仅用于功能演示，不代表真实经营成果。'
  ], 17000, true)
  await show(admin, 'http://127.0.0.1:5183/stores', '03 总部端｜门店管理', [
    '门店管理页面用于维护演示门店的基础信息，为顾客预约和门店业务提供支持。',
    '在权限设计上，系统同时控制页面、后端接口和敏感字段；额外敏感访问需要经过申请和审批。'
  ], 17000)
  await show(admin, 'http://127.0.0.1:5183/report', '03 总部端｜营收报表', [
    '营收报表进一步展示订单量、营收、客单价和销售趋势，用于验证总部端的数据统计与图表展示功能。',
    '当前版本已经通过55项后端单元测试，三个前端也都完成了生产构建。'
  ], 18000, true)
  await finishSegment(admin)
} finally {
  fs.writeFileSync(path.join(workDir, 'teacher-timeline.json'), JSON.stringify({ segments: timeline, errors }, null, 2), 'utf8')
  await browser.close()
}

console.log(JSON.stringify({ segments: timeline.map(x => x.file), errors }, null, 2))
