/**
 * 窄屏（手机）复查：预约页「我的预约」、选镜页 SKU 行是否会挤在一起。
 * 用法： node tunnel/shot-customer-mobile.js [baseUrl]
 */
const path = require('path');
const PW = path.join(__dirname, '..', '..', '.tools', 'browser', 'node_modules', 'playwright-core');
const BASE = process.argv[2] || 'http://127.0.0.1:5190';

(async () => {
  const { chromium } = require(PW);
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  const page = await browser.newPage({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
  await page.goto(BASE + '/customer/login', { waitUntil: 'domcontentloaded', timeout: 45000 });
  await page.waitForSelector('input[placeholder*="customer01"]', { timeout: 20000 });
  await page.fill('input[placeholder*="customer01"]', 'customer01');
  await page.fill('input[type="password"]', '123456');
  await page.click('button.login-submit');
  await page.waitForTimeout(2500);

  for (const [name, route] of [['booking', '/customer/booking'], ['shop', '/customer/shop']]) {
    await page.goto(BASE + route, { waitUntil: 'domcontentloaded', timeout: 45000 });
    await page.waitForTimeout(3000);
    // 有没有元素横向溢出视口（窄屏最常见的破版）
    const overflow = await page.evaluate(() => {
      const bad = [];
      document.querySelectorAll('.mine-item, .sku, .card').forEach((el) => {
        const r = el.getBoundingClientRect();
        if (r.width > 0 && (r.right > window.innerWidth + 1 || el.scrollWidth > el.clientWidth + 1)) {
          bad.push({ cls: el.className, w: Math.round(r.width), right: Math.round(r.right), scrollW: el.scrollWidth });
        }
      });
      return { docScrollW: document.documentElement.scrollWidth, winW: window.innerWidth, bad: bad.slice(0, 5) };
    });
    console.log(`[${name}] ${JSON.stringify(overflow)}`);
    await page.screenshot({ path: path.join(__dirname, 'logs', `shot-mobile-${name}.png`), fullPage: false });
  }
  await browser.close();
})();
