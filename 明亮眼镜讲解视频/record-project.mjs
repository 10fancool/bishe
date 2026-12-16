import { createRequire } from 'node:module'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const require = createRequire('C:/Users/fancool/Desktop/毕设/.tools/browser/package.json')
const { chromium } = require('playwright-core')
const workDir = path.dirname(fileURLToPath(import.meta.url))
const rawDir = path.join(workDir, 'raw')
fs.mkdirSync(rawDir, { recursive: true })

const browser = await chromium.launch({
  headless: true,
  executablePath: 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe'
})

const timeline = []
const errors = []
const viewport = { width: 1600, height: 900 }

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
    recordVideo: { dir: rawDir, size: viewport },
    storageState
  })
  const page = await context.newPage()
  watch(page)
  return { context, page, file, startedAt: Date.now(), marks: [] }
}

async function finishSegment(segment) {
  const video = segment.page.video()
  await segment.context.close()
  if (video) await video.saveAs(path.join(rawDir, segment.file))
  timeline.push({
    file: segment.file,
    durationEstimate: (Date.now() - segment.startedAt) / 1000,
    marks: segment.marks
  })
}

async function show(segment, url, chapter, caption, hold = 9000, scroll = false) {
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
    caption,
    start: (captionStart - segment.startedAt) / 1000,
    end: (Date.now() - segment.startedAt) / 1000
  })
}

async function recordStatic(file, title, subtitle, caption, hold = 6000) {
  const segment = await newRecordedPage(file)
  await segment.page.setContent(`<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><style>
    *{box-sizing:border-box}body{margin:0;width:1600px;height:900px;background:#fcfcfa;color:#18263a;font-family:'Microsoft YaHei','微软雅黑',sans-serif;display:flex;align-items:center;justify-content:center}
    main{width:1240px;padding:70px 80px;border-top:5px solid #1e3c78;border-bottom:1px solid #d8dee6}
    h1{margin:0 0 34px;font-size:56px;line-height:1.35;font-weight:700;letter-spacing:1px}
    p{margin:0;color:#519d78;font-size:30px;line-height:1.6;font-weight:600}
    small{display:block;margin-top:70px;color:#69788c;font-size:22px;letter-spacing:3px}
  </style></head><body><main><h1>${title}</h1><p>${subtitle}</p><small>真实项目界面 · 功能流程 · 无声字幕讲解</small></main></body></html>`, { waitUntil: 'load' })
  await segment.page.waitForTimeout(700)
  const start = Date.now()
  await segment.page.waitForTimeout(hold)
  segment.marks.push({ chapter: '项目讲解', caption, start: (start - segment.startedAt) / 1000, end: (Date.now() - segment.startedAt) / 1000 })
  await finishSegment(segment)
}

try {
  await recordStatic(
    '00-intro.webm',
    '明亮视光连锁眼镜门店<br>验光配镜管理系统',
    '顾客端 · 门店端 · 总部端',
    '明亮视光连锁眼镜门店验光配镜管理系统\N项目功能讲解与真实界面演示',
    6000
  )

  const customerState = await loginState(5181, 'customer01 或注册手机号', 'customer01')
  const customer = await newRecordedPage('01-customer.webm', customerState)
  await show(customer, 'http://127.0.0.1:5181/home', '01 顾客端', '顾客端整合预约、选购、验光报告和订单查询，覆盖完整配镜旅程。', 8000)
  await show(customer, 'http://127.0.0.1:5181/booking', '01 顾客端｜预约验光', '预约验光可选择日期与门店，并查看已有预约和门店位置。', 9000, true)
  await show(customer, 'http://127.0.0.1:5181/shop', '01 顾客端｜选购配镜', '选购配镜集中展示镜架、镜片、规格、价格、库存和取镜门店。', 9000, true)
  await show(customer, 'http://127.0.0.1:5181/report', '01 顾客端｜验光报告', '验光报告保存处方信息、双眼参数与变化趋势，形成个人视觉档案。', 11000, true)
  await finishSegment(customer)

  const storeState = await loginState(5182, '例如 manager01', 'manager01')
  const store = await newRecordedPage('02-store.webm', storeState)
  await show(store, 'http://127.0.0.1:5182/todo', '02 门店端｜今日待办', '门店工作台聚合处方复核、预约、加工和取镜任务，帮助岗位安排今日工作。', 10000)
  await show(store, 'http://127.0.0.1:5182/optometry', '02 门店端｜验光管理', '验光管理结构化录入右眼、左眼、瞳距、眼压和备注，并保存复核与版本信息。', 11000, true)
  await show(store, 'http://127.0.0.1:5182/orders', '02 门店端｜订单管理', '订单管理跟踪审核、支付、加工、质检和取镜状态，保证流程按顺序流转。', 11000, true)
  await finishSegment(store)

  const adminState = await loginState(5183, '例如 hq01', 'hq01')
  const admin = await newRecordedPage('03-admin.webm', adminState)
  await show(admin, 'http://127.0.0.1:5183/home', '03 总部端｜运营概览', '总部运营概览汇总营收趋势、门店对比和品类贡献，形成连锁管理视角。', 10000, true)
  await show(admin, 'http://127.0.0.1:5183/stores', '03 总部端｜门店管理', '门店管理统一维护演示门店信息，为跨门店业务提供基础数据。', 8000)
  await show(admin, 'http://127.0.0.1:5183/report', '03 总部端｜营收报表', '营收报表展示订单、营收、客单价和销售趋势，页面数据均为演示数据。', 10000, true)
  await finishSegment(admin)

  await recordStatic(
    '04-outro.webm',
    '三端协同，贯通验光配镜业务',
    '统一业务流程 · 清晰角色边界 · 完整数据记录',
    '系统通过三端协同、统一网关和权限控制，支撑验光配镜业务闭环。',
    6000
  )
} finally {
  fs.writeFileSync(path.join(workDir, 'recording-timeline.json'), JSON.stringify({ segments: timeline, errors }, null, 2), 'utf8')
  await browser.close()
}

console.log(JSON.stringify({ segments: timeline.map(x => x.file), errors }, null, 2))
