/**
 * 当天已过时段检查：探针应显示"已过点"且 disabled，未来时段仍可点。
 * 用法： node tunnel/check-past-slots.js [baseUrl]
 */
const path = require('path');
const PW = path.join(__dirname, '..', '..', '.tools', 'browser', 'node_modules', 'playwright-core');
const BASE = process.argv[2] || 'http://127.0.0.1:5190';

(async () => {
  const { chromium } = require(PW);
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } });
  await page.goto(BASE + '/customer/login', { waitUntil: 'domcontentloaded', timeout: 45000 });
  await page.waitForSelector('input[placeholder*="customer01"]');
  await page.fill('input[placeholder*="customer01"]', 'customer01');
  await page.fill('input[type="password"]', '123456');
  await page.click('button.login-submit');
  await page.waitForTimeout(2500);

  await page.goto(BASE + '/customer/booking', { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('.slot', { timeout: 25000 });
  await page.waitForTimeout(1500);

  const now = await page.evaluate(() => {
    const d = new Date();
    const pad = (n) => String(n).padStart(2, '0');
    return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
  });
  console.log('浏览器当前时间:', now);

  const rows = await page.evaluate(() =>
    Array.from(document.querySelectorAll('.slot')).slice(0, 8).map((el) => ({
      t: el.querySelector('.t')?.textContent?.trim(),
      who: el.querySelector('.o')?.textContent?.trim(),
      st: el.querySelector('.st')?.textContent?.trim(),
      disabled: el.disabled,
      past: el.classList.contains('past')
    }))
  );
  console.table(rows);

  const pastCount = rows.filter((r) => r.past).length;
  const futureEnabled = rows.filter((r) => !r.past && !r.disabled).length;
  console.log(`前 8 个时段：已过点 ${pastCount} 个，仍可约 ${futureEnabled} 个`);

  // 推荐位是否跳过了已过时段
  const rec = await page.locator('.recommend').count()
    ? (await page.locator('.recommend').innerText()).replace(/\s+/g, ' ')
    : '(今天没有可约号源，显示提示)';
  console.log('推荐位:', rec);
  await page.screenshot({ path: path.join(__dirname, 'logs', 'shot-booking-past-slots.png') });
  await browser.close();
})();
