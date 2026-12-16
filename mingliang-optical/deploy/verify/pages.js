// 全站接口回归：按页面分组，逐个调用，输出失败项
const BASE = 'http://127.0.0.1:8080/api';

async function login(u) {
  const r = await fetch(BASE + '/user/login', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: u, password: '123456' })
  }).then(r => r.json());
  return r.data;
}

function client(token) {
  return async (method, path, body) => {
    const r = await fetch(BASE + path, {
      method,
      headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
      body: body ? JSON.stringify(body) : undefined
    });
    let j = null;
    try { j = await r.json(); } catch (e) {}
    return { http: r.status, code: j && j.code, msg: j && j.msg, data: j && j.data };
  };
}

const results = [];
async function check(page, label, fn, expect = 0) {
  try {
    const r = await fn();
    const ok = r.code === expect;
    results.push({ page, label, ok, code: r.code, msg: r.msg });
    if (!ok) console.log(`FAIL  [${page}] ${label} -> code=${r.code} ${r.msg || ''}`);
  } catch (e) {
    results.push({ page, label, ok: false, code: -1, msg: e.message });
    console.log(`ERR   [${page}] ${label} -> ${e.message}`);
  }
}

(async () => {
  const admin = await login('admin');
  const A = client(admin.token);

  // ---------- 后台 ----------
  await check('工作台', '订单列表', () => A('GET', '/trade/orders'));
  await check('工作台', '库存列表', () => A('GET', '/inventory/list'));

  await check('门店管理', '门店列表', () => A('GET', '/store/list'));
  await check('门店管理', '门店验光师', () => A('GET', '/store/1/optometrists'));

  await check('验光师档案', '验光师全量', () => A('GET', '/store/optometrist/list'));
  await check('排班号源', '号源查询', () => A('GET', '/store/slots?optometristId=1&date=' + new Date().toISOString().slice(0, 10)));

  await check('预约管理', '预约列表', () => A('GET', '/store/appointments?storeId=1'));
  await check('验光建档', '会员验光单', () => A('GET', '/store/optometry/member/1'));
  await check('处方复核', '待复核', () => A('GET', '/store/optometry/review/pending'));

  await check('商品管理', '商品全量', () => A('GET', '/trade/products?includeOffline=true'));
  await check('订单管理', '订单分页', () => A('GET', '/trade/orders/page?page=1&size=10'));
  await check('订单管理', '订单详情', async () => {
    const p = await A('GET', '/trade/orders/page?page=1&size=1');
    const no = p.data && p.data.list[0] && p.data.list[0].orderNo;
    return no ? A('GET', '/trade/orders/' + no) : { code: 0 };
  });
  await check('订单管理', '可流转状态', async () => {
    const p = await A('GET', '/trade/orders/page?page=1&size=1');
    const no = p.data && p.data.list[0] && p.data.list[0].orderNo;
    return no ? A('GET', '/trade/orders/' + no + '/next') : { code: 0 };
  });

  await check('库存查询', '库存流水', () => A('GET', '/inventory/logs'));
  await check('加工中心', '加工单列表', () => A('GET', '/trade/lab/list'));
  await check('加工中心', '待取镜订单', () => A('GET', '/trade/orders?status=PENDING_PICKUP'));

  await check('会员管理', '会员列表', () => A('GET', '/user/member/list'));
  await check('会员管理', '积分流水', () => A('GET', '/user/member/1/points'));
  await check('调修工单', '工单列表', () => A('GET', '/trade/repair/list'));
  await check('营收报表', '报表汇总', () => A('GET', '/trade/report/summary'));
  await check('日志审计', '审计列表', () => A('GET', '/user/audit/list?limit=10'));

  // ---------- 会员自助接口（员工代客操作也会用到） ----------
  const cust = await login('customer01');
  const C = client(cust.token);

  await check('会员', '会员档案', () => C('GET', '/user/member/1'));
  await check('会员', '积分流水', () => C('GET', '/user/member/1/points'));
  await check('会员', '本人订单', () => C('GET', '/trade/orders?memberId=1'));
  await check('会员', '本人验光报告', () => C('GET', '/store/optometry/member/1'));
  await check('会员', '门店库存摘要', () => C('GET', '/inventory/availability?storeId=1'));

  const failed = results.filter(r => !r.ok);
  console.log(`\n共 ${results.length} 项，失败 ${failed.length} 项`);
  if (failed.length) {
    failed.forEach(f => console.log(`  FAIL [${f.page}] ${f.label}: ${f.msg}`));
    process.exit(1);
  }
})();
