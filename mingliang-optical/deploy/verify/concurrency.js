/**
 * 并发正确性验证脚本（C3）
 *
 * 用法：node deploy/verify/concurrency.js
 * 前置：6 个服务已启动（start-local.ps1），MySQL 可用。
 * 输出：控制台结果 + evidence/concurrency-result.json
 *
 * 只做只读校验与业务写操作，不直接改表结构；重置库存/号源用 SQL 是为了可复现。
 */
const fs = require('fs');
const path = require('path');
const { execSync } = require('child_process');

const BASE = 'http://127.0.0.1:8080/api';
const MYSQL_CANDIDATES = [
  process.env.MYSQL_BIN,
  process.env.MYSQL,
  'E:\\code\\mysql\\server\\bin\\mysql.exe',
  'C:\\Program Files\\MySQL\\MySQL Server 8.0\\bin\\mysql.exe'
].filter(Boolean);
const MYSQL = MYSQL_CANDIDATES.find((candidate) => !candidate.includes('\\') || fs.existsSync(candidate)) ||
  'mysql';
const MYSQL_USER = process.env.MYSQL_USER || 'root';
const MYSQL_PASSWORD = process.env.MYSQL_PASSWORD || 'root';
const OUT_DIR = path.join(__dirname, '..', '..', 'evidence');

let token = '';

async function req(method, p, body, overrideToken) {
  const authToken = overrideToken || token;
  const res = await fetch(BASE + p, {
    method,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      ...(authToken ? { Authorization: 'Bearer ' + authToken } : {})
    },
    body: body ? JSON.stringify(body) : undefined
  });
  return res.json();
}

function sql(q) {
  return execSync(`"${MYSQL}" -u${MYSQL_USER} -p${MYSQL_PASSWORD} -N -e "${q}" 2>nul`)
    .toString()
    .trim();
}

function inventory(skuId, storeId) {
  const out = sql(`select qty,locked from ml_inventory.inventory where sku_id=${skuId} and store_id=${storeId}`);
  const [qty, locked] = out.split('\t').map(Number);
  return { qty, locked, available: qty - locked };
}

async function main() {
  const login = await req('POST', '/user/login', { username: 'admin', password: '123456' });
  token = login.data.token;
  // 订单审核是独立岗位：这里用店长（ORDER_AUDIT）审核，不能用下单人自审
  const managerLogin = await req('POST', '/user/login', { username: 'manager01', password: '123456' });
  const managerToken = managerLogin.data.token;

  const report = { time: new Date().toISOString(), cases: [] };

  // ---------- 用例 1：库存防超卖 ----------
  const SKU = Number(process.env.SKU_ID || 2);
  const STORE = 1;
  sql(`update ml_inventory.inventory set qty=10, locked=0 where sku_id=${SKU} and store_id=${STORE}`);

  const orders = await Promise.all(
    Array.from({ length: 20 }, () =>
      req('POST', '/trade/orders', {
        storeId: STORE,
        memberId: 1,
        delegationReason: '并发验收脚本代客下单',
        items: [{ skuId: SKU, qty: 1 }]
      })
    )
  );
  const okOrders = orders.filter((r) => r.code === 0);
  const afterLock = inventory(SKU, STORE);

  for (const r of okOrders) {
    const no = r.data.orderNo;
    // 待审核订单必须由审核岗放行；不能用通用 advance 绕过
    await req('POST', `/trade/orders/${no}/audit?pass=true&remark=${encodeURIComponent('并发验收：库存锁定核对无误')}`, undefined, managerToken);
    await req('POST', `/trade/orders/${no}/pay`);
  }
  const afterPay = inventory(SKU, STORE);

  report.cases.push({
    name: '库存并发（20 单抢 10 件）',
    expect: '成功 10 / 失败 10；支付后 qty=0、locked=0',
    actual: { success: okOrders.length, failed: orders.length - okOrders.length, afterLock, afterPay },
    pass:
      okOrders.length === 10 &&
      orders.length - okOrders.length === 10 &&
      afterPay.qty === 0 &&
      afterPay.locked === 0
  });

  // ---------- 用例 2：号源防超约 ----------
  const testDate = new Date();
  testDate.setDate(testDate.getDate() + 7);
  const pad = (value) => String(value).padStart(2, '0');
  const tomorrow = `${testDate.getFullYear()}-${pad(testDate.getMonth() + 1)}-${pad(testDate.getDate())}`;
  await req('POST', '/store/slots/batch', {
    storeId: 1,
    optometristId: 1,
    dateFrom: tomorrow,
    dateTo: tomorrow,
    templates: [{ startTime: '19:00', endTime: '19:30', capacity: 5 }]
  });
  const slots = await req('GET', `/store/slots?optometristId=1&date=${tomorrow}`);
  const slot = (slots.data || []).find((s) => String(s.startTime).startsWith('19:00'));

  let success = 0;
  let failed = 0;
  if (slot) {
    // 让脚本可重复运行：先把测试号源恢复为空。
    sql(`update ml_store.schedule_slot set booked=0 where id=${slot.id}`);
    const results = await Promise.all(
      Array.from({ length: 20 }, () =>
        req('POST', '/store/appointments', {
          memberId: 1,
          storeId: 1,
          optometristId: 1,
          slotId: slot.id,
          // 员工替会员预约属于「代客办理」，后端要求写明委托依据；不带会被业务规则拦下，
          // 那 20 次都会失败，测不出并发正确性。
          delegationReason: '并发验收脚本代客预约'
        })
      )
    );
    success = results.filter((r) => r.code === 0).length;
    failed = results.length - success;
  }
  const booked = sql(`select booked from ml_store.schedule_slot where id=${slot ? slot.id : 0}`);

  report.cases.push({
    name: '号源并发（capacity=5，20 人抢）',
    expect: '成功 5 / 失败 15；booked=5',
    actual: { success, failed, booked: Number(booked) },
    pass: success === 5 && failed === 15 && Number(booked) === 5
  });

  fs.mkdirSync(OUT_DIR, { recursive: true });
  fs.writeFileSync(path.join(OUT_DIR, 'concurrency-result.json'), JSON.stringify(report, null, 2), 'utf8');

  for (const c of report.cases) {
    console.log(`${c.pass ? 'PASS' : 'FAIL'}  ${c.name}`);
    console.log(`      ${JSON.stringify(c.actual)}`);
  }
  console.log('\n结果已写入 evidence/concurrency-result.json');
  process.exit(report.cases.every((c) => c.pass) ? 0 : 1);
}

main().catch((e) => {
  console.error('FAIL', e.message);
  process.exit(1);
});
