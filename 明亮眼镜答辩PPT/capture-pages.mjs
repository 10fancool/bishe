import { createRequire } from 'node:module'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const require = createRequire('C:/Users/fancool/Desktop/毕设/.tools/browser/package.json')
const { chromium } = require('playwright-core')
const workDir = path.dirname(fileURLToPath(import.meta.url))
const outputDir = path.join(workDir, 'screenshots')
fs.mkdirSync(outputDir, { recursive: true })

const browser = await chromium.launch({
  headless: true,
  executablePath: 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe'
})

const records = []
const errors = []

async function makePage() {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 })
  const page = await context.newPage()
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (message.type() === 'error') errors.push(message.text())
  })
  return { context, page }
}

async function capture(page, url, name) {
  await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 })
  await page.waitForTimeout(2500)
  const file = path.join(outputDir, `${name}.png`)
  await page.screenshot({ path: file, fullPage: false })
  records.push({
    name,
    url: page.url(),
    title: await page.title(),
    text: (await page.locator('body').innerText()).slice(0, 12000),
    screenshot: file
  })
}

try {
  {
    const { context, page } = await makePage()
    await page.goto('http://127.0.0.1:5181/login', { waitUntil: 'domcontentloaded' })
    await page.locator('input[placeholder="customer01 或注册手机号"]').fill('customer01')
    await page.locator('input[type="password"]').fill('123456')
    await page.locator('.login-submit').click()
    await page.waitForURL(url => !url.pathname.includes('/login'), { timeout: 20000 })
    await capture(page, 'http://127.0.0.1:5181/home', '顾客端-首页')
    await capture(page, 'http://127.0.0.1:5181/shop', '顾客端-选购配镜')
    await capture(page, 'http://127.0.0.1:5181/booking', '顾客端-预约验光')
    await capture(page, 'http://127.0.0.1:5181/report', '顾客端-验光报告')
    await context.close()
  }

  {
    const { context, page } = await makePage()
    await page.goto('http://127.0.0.1:5182/login', { waitUntil: 'domcontentloaded' })
    await page.locator('input[placeholder="例如 manager01"]').fill('manager01')
    await page.locator('input[type="password"]').fill('123456')
    await page.locator('.login-submit').click()
    await page.waitForURL(url => !url.pathname.includes('/login'), { timeout: 20000 })
    await capture(page, 'http://127.0.0.1:5182/todo', '门店端-今日待办')
    await capture(page, 'http://127.0.0.1:5182/appointments', '门店端-预约管理')
    await capture(page, 'http://127.0.0.1:5182/optometry', '门店端-验光管理')
    await capture(page, 'http://127.0.0.1:5182/orders', '门店端-订单管理')
    await capture(page, 'http://127.0.0.1:5182/inventory', '门店端-库存管理')
    await context.close()
  }

  {
    const { context, page } = await makePage()
    await page.goto('http://127.0.0.1:5183/login', { waitUntil: 'domcontentloaded' })
    await page.locator('input[placeholder="例如 hq01"]').fill('hq01')
    await page.locator('input[type="password"]').fill('123456')
    await page.locator('.login-submit').click()
    await page.waitForURL(url => !url.pathname.includes('/login'), { timeout: 20000 })
    await capture(page, 'http://127.0.0.1:5183/home', '总部端-运营概览')
    await capture(page, 'http://127.0.0.1:5183/stores', '总部端-门店管理')
    await capture(page, 'http://127.0.0.1:5183/report', '总部端-营收报表')
    await capture(page, 'http://127.0.0.1:5183/members', '总部端-会员管理')
    await context.close()
  }
} finally {
  fs.writeFileSync(path.join(workDir, 'runtime-pages.json'), JSON.stringify({ records, errors }, null, 2), 'utf8')
  await browser.close()
}

console.log(JSON.stringify({ screenshots: records.length, errors }, null, 2))
