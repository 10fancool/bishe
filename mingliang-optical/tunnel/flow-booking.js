/**
 * 预约页「我的预约」闭环冒烟：选号 → 预约成功留在本页 → 列表出现新预约 → 取消成功。
 * 用法： node tunnel/flow-booking.js [baseUrl] [账号]
 */
const path = require('path');
const PW = path.join(__dirname, '..', '..', '.tools', 'browser', 'node_modules', 'playwright-core');
const BASE = process.argv[2] || 'http://127.0.0.1:5190';
const USER = process.argv[3] || '13900139002';

(async () => {
  const { chromium } = require(PW);
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  const page = await browser.newPage({ viewport: { width: 1440, height: 960 } });
  const errors = [];
  page.on('pageerror', (e) => errors.push(String(e).slice(0, 160)));

  await page.goto(BASE + '/customer/login', { waitUntil: 'domcontentloaded', timeout: 45000 });
  await page.waitForSelector('input[placeholder*="customer01"]');
  await page.fill('input[placeholder*="customer01"]', USER);
  await page.fill('input[type="password"]', '123456');
  await page.click('button.login-submit');
  await page.waitForTimeout(2500);

  await page.goto(BASE + '/customer/booking', { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('.mine', { timeout: 20000 });
  await page.waitForTimeout(2000);
  const before = await page.locator('.mine-item').count();
  console.log(`我的预约（预约前）: ${before} 条`);

  // 点「约最早号源」
  const rec = page.locator('.recommend button');
  if (!(await rec.count())) {
    console.log('没有推荐号源，改为点第一个可用时段');
    await page.locator('.slot:not(.full)').first().click();
  } else {
    await rec.first().click();
  }
  await page.waitForTimeout(3500);
  const after = await page.locator('.mine-item').count();
  const first = after ? (await page.locator('.mine-item').first().innerText()).replace(/\s+/g, ' ') : '';
  console.log(`我的预约（预约后）: ${after} 条`);
  console.log(`最新一条: ${first}`);
  console.log(`URL 是否还在 booking: ${page.url().includes('/booking')}`);
  await page.screenshot({ path: path.join(__dirname, 'logs', 'shot-booking-after-submit.png') });

  // 取消最新那条，验证状态回流
  if (after) {
    await page.locator('.mine-item').first().locator('button').first().click();
    await page.waitForTimeout(600);
    const confirmBtn = page.locator('.el-message-box__btns .el-button--primary');
    if (await confirmBtn.count()) {
      await confirmBtn.click();
      await page.waitForTimeout(2500);
    }
    const text = (await page.locator('.mine').innerText()).replace(/\s+/g, ' ');
    console.log(`取消后我的预约区: ${text.slice(0, 200)}`);
  }
  if (errors.length) console.log('页面报错: ' + errors.slice(0, 3).join(' | '));
  await browser.close();
})();
