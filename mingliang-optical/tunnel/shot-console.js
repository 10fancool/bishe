/**
 * 店铺端截图冒烟：登录指定门店账号，拍「待办 / 排班」两张图。
 * 用法： node tunnel/shot-console.js [baseUrl] [账号] [密码]
 *   例： node tunnel/shot-console.js https://xxx.trycloudflare.com manager02 123456
 */
const path = require('path');
const PW = path.join(__dirname, '..', '..', '.tools', 'browser', 'node_modules', 'playwright-core');

const BASE = process.argv[2] || 'http://127.0.0.1:5190';
const USER = process.argv[3] || 'manager02';
const PASS = process.argv[4] || '123456';

(async () => {
  const { chromium } = require(PW);
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  const page = await browser.newPage({ viewport: { width: 1500, height: 950 } });
  const errors = [];
  page.on('pageerror', (e) => errors.push(String(e).slice(0, 160)));
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text().slice(0, 160)); });

  await page.goto(BASE + '/console/login', { waitUntil: 'domcontentloaded', timeout: 45000 });
  await page.waitForSelector('input[placeholder="例如 manager01"]', { timeout: 20000 });
  const demoCount = await page.locator('.demo-list button').count();
  const demoText = await page.locator('.demo-list').innerText();
  console.log(`demo 账号按钮: ${demoCount}`);
  console.log(demoText.replace(/\n+/g, ' | '));
  await page.screenshot({ path: path.join(__dirname, 'logs', `shot-console-login.png`) });

  await page.fill('input[placeholder="例如 manager01"]', USER);
  await page.fill('input[type="password"]', PASS);
  await page.click('button.login-submit');
  await page.waitForTimeout(4000);
  console.log(`登录后 URL: ${page.url()}`);
  const text = await page.evaluate(() => document.body.innerText.replace(/\s+/g, ' ').slice(0, 260));
  console.log(`工作台文本: ${text}`);
  await page.screenshot({ path: path.join(__dirname, 'logs', `shot-console-todo-${USER}.png`), fullPage: false });

  for (const [name, route] of [
    ['schedule', '/console/schedule'],
    ['orders', '/console/orders'],
    ['repair', '/console/repair'],
    ['access', '/console/access-approvals']
  ]) {
    await page.goto(BASE + route, { waitUntil: 'domcontentloaded', timeout: 45000 });
    await page.waitForTimeout(2500);
    const t = await page.evaluate(() => document.body.innerText.replace(/\s+/g, ' ').slice(0, 200));
    console.log(`${name}: ${t}`);
    await page.screenshot({ path: path.join(__dirname, 'logs', `shot-console-${name}-${USER}.png`) });
  }

  if (errors.length) console.log('控制台报错: ' + errors.slice(0, 3).join(' | '));
  await browser.close();
})();
