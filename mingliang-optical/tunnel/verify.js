/**
 * 用 Playwright 打开统一入口，检查三端能否正常渲染、控制台有没有报错。
 * 用法： node tunnel/verify.js [baseUrl]
 * 依赖： 毕设\.tools\browser\node_modules\playwright-core（本机已装）
 */
const path = require('path');

const BASE = process.argv[2] || 'http://127.0.0.1:5190';
const PW = path.join(__dirname, '..', '..', '.tools', 'browser', 'node_modules', 'playwright-core');

const TARGETS = [
  { key: 'launcher', path: '/', expect: '明亮视光' },
  { key: 'customer', path: '/customer/', expect: '顾客' },
  { key: 'console', path: '/console/', expect: '店铺' },
  { key: 'admin', path: '/admin/', expect: '管理' }
];

(async () => {
  const { chromium } = require(PW);
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  const page = await ctx.newPage();

  const errors = [];
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text().slice(0, 200)); });
  page.on('pageerror', (e) => errors.push('pageerror: ' + String(e).slice(0, 200)));

  let bad = 0;
  for (const t of TARGETS) {
    errors.length = 0;
    const url = BASE + t.path;
    let title = '';
    try {
      const resp = await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 45000 });
      await page.waitForTimeout(2500);
      title = await page.title();
      const text = await page.evaluate(() => document.body.innerText.slice(0, 300));
      const ok = resp && resp.ok() && text.length > 0;
      console.log(`${t.key.padEnd(9)} ${resp ? resp.status() : '-'}  title=${title}  text=${JSON.stringify(text.replace(/\s+/g, ' ').slice(0, 80))}`);
      if (!ok) bad++;
      await page.screenshot({ path: path.join(__dirname, 'logs', `shot-${t.key}.png`), fullPage: false });
    } catch (e) {
      bad++;
      console.log(`${t.key.padEnd(9)} FAILED: ${e.message.split('\n')[0]}`);
    }
    if (errors.length) console.log('   console errors: ' + errors.slice(0, 3).join(' | '));
  }

  // 顾客端走一遍真实登录，确认路由 base 与接口同源都正常
  try {
    await page.goto(BASE + '/customer/login', { waitUntil: 'domcontentloaded', timeout: 45000 });
    await page.waitForSelector('input[placeholder*="customer01"]', { timeout: 20000 });
    await page.fill('input[placeholder*="customer01"]', 'customer01');
    await page.fill('input[type="password"]', '123456');
    await page.click('button.login-submit');
    await page.waitForTimeout(4000);
    const url2 = page.url();
    const text = await page.evaluate(() => document.body.innerText.slice(0, 200).replace(/\s+/g, ' '));
    const ok = /\/customer\/(home|$)/.test(url2) || !/\/login/.test(url2);
    console.log(`login     ${ok ? 'OK' : 'CHECK'}  URL=${url2}`);
    console.log(`          text=${JSON.stringify(text.slice(0, 100))}`);
    await page.screenshot({ path: path.join(__dirname, 'logs', 'shot-after-login.png') });
  } catch (e) {
    console.log('login     FAILED: ' + e.message.split('\n')[0]);
  }

  await browser.close();
  console.log(bad ? `\n结果：${bad} 个页面异常` : '\n结果：全部正常');
})();
