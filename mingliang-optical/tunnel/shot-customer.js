/**
 * 顾客端问题复现：登录后依次拍 预约页 / 选镜页 / 首页，并打印关键文本。
 * 用法： node tunnel/shot-customer.js [baseUrl] [账号]
 */
const path = require('path');
const PW = path.join(__dirname, '..', '..', '.tools', 'browser', 'node_modules', 'playwright-core');

const BASE = process.argv[2] || 'http://127.0.0.1:5190';
const USER = process.argv[3] || 'customer01';

(async () => {
  const { chromium } = require(PW);
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  const page = await browser.newPage({ viewport: { width: 1440, height: 960 } });
  const errors = [];
  page.on('pageerror', (e) => errors.push('pageerror: ' + String(e).slice(0, 160)));
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text().slice(0, 160)); });

  // 登录
  await page.goto(BASE + '/customer/login', { waitUntil: 'domcontentloaded', timeout: 45000 });
  await page.waitForSelector('input[placeholder*="customer01"]', { timeout: 20000 });
  await page.fill('input[placeholder*="customer01"]', USER);
  await page.fill('input[type="password"]', '123456');
  await page.click('button.login-submit');
  await page.waitForTimeout(3000);
  console.log('登录后 URL:', page.url());

  for (const [name, route] of [['booking', '/customer/booking'], ['shop', '/customer/shop']]) {
    errors.length = 0;
    await page.goto(BASE + route, { waitUntil: 'domcontentloaded', timeout: 45000 });
    await page.waitForTimeout(3500);
    const text = await page.evaluate(() => document.body.innerText.replace(/\s+/g, ' ').slice(0, 400));
    console.log(`\n[${name}] URL=${page.url()}`);
    console.log(`[${name}] text: ${text}`);
    const counts = await page.evaluate(() => ({
      cards: document.querySelectorAll('article, .product-card, .spu-card, .card').length,
      checks: document.querySelectorAll('.el-checkbox, .el-checkbox-button').length,
      imgs: Array.from(document.images).filter((i) => i.naturalWidth > 0).length,
      imgsTotal: document.images.length
    }));
    console.log(`[${name}] 元素统计: ${JSON.stringify(counts)}`);
    if (errors.length) console.log(`[${name}] 报错: ${errors.slice(0, 3).join(' | ')}`);
    await page.screenshot({ path: path.join(__dirname, 'logs', `shot-customer-${name}.png`), fullPage: false });
  }

  await browser.close();
})();
