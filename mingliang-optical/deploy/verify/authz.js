/**
 * 越权与接口鉴权验证（A1 验收）
 *
 * 用法：node deploy/verify/authz.js
 * 前置：6 个服务已启动，演示账号已初始化（customer01 / sales01 / admin）。
 */
const BASE = 'http://127.0.0.1:8080/api';

async function login(u) {
  const r = await fetch(BASE + '/user/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: u, password: '123456' })
  }).then((r) => r.json());
  return r.data;
}

function api(token) {
  return async (method, path, body, extraHeaders = {}) => {
    const r = await fetch(BASE + path, {
      method,
      headers: {
        'Content-Type': 'application/json',
        ...extraHeaders,
        Authorization: 'Bearer ' + token
      },
      body: body ? JSON.stringify(body) : undefined
    });
    let j = null;
    try {
      j = await r.json();
    } catch (e) {
      /* ignore */
    }
    return { code: j && j.code, msg: j && j.msg, data: j && j.data };
  };
}

let failed = 0;
const show = (label, r, expect) => {
  const ok = r.code === expect;
  if (!ok) failed++;
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${label.padEnd(40)} code=${r.code} ${r.code !== 0 ? r.msg || '' : ''}`);
};

(async () => {
  const customer = await login('customer01'); // memberId = 1
  const sales = await login('sales01');       // storeId = 1
  const admin = await login('admin');
  const manager = await login('manager01');   // STORE_MGR + ORDER_AUDIT, storeId = 1
  const lab = await login('lab01');           // LAB, storeId = 1
  const qc = await login('qc01');             // QC, storeId = 1

  const c = api(customer.token);
  const s = api(sales.token);
  const a = api(admin.token);
  const m = api(manager.token);
  const lb = api(lab.token);
  const q = api(qc.token);

  console.log('--- 消费者越权 ---');
  show('查自己的验光报告 memberId=1', await c('GET', '/store/optometry/member/1'), 0);
  show('查别人的验光报告 memberId=2', await c('GET', '/store/optometry/member/2'), 403);
  show('查别人的会员档案 /user/member/2', await c('GET', '/user/member/2'), 403);
  show('查别人的积分', await c('GET', '/user/member/2/points'), 403);
  show('会员列表（员工才可）', await c('GET', '/user/member/list'), 403);
  show('消费者查营收报表', await c('GET', '/trade/report/summary'), 403);
  show('消费者查号源明细（含容量数字）', await c('GET', '/store/slots?optometristId=1&date=2099-01-01'), 403);
  show('直接调用库存锁定', await c('POST', '/inventory/lock', {
    skuId: 1, storeId: 1, qty: 1, bizNo: 'AUTHZ-DENY'
  }), 403);
  show('伪造内部审计写入', await c('POST', '/user/audit', {
    userId: 1, username: 'customer01', action: 'FORGED', detail: 'should be denied'
  }), 403);
  show('消费者库存摘要缺少门店', await c('GET', '/inventory/availability'), 400);
  show('消费者直接扣减积分', await c('POST',
    '/user/member/1/points/redeem?points=100&bizNo=AUTHZ-DENY'), 403);
  show('网关剥离伪造内部令牌', await c('POST', '/inventory/lock', {
    skuId: 1, storeId: 1, qty: 1, bizNo: 'FORGED-INTERNAL'
  }, {
    'X-Internal-Token': 'mingliang-internal-dev-token-change-me'
  }), 403);
  show('网关剥离伪造角色头', await c('GET', '/user/audit/list', null, {
    'X-User-Roles': 'SYS_ADMIN',
    'X-User-Id': '1'
  }), 403);

  console.log('\n--- 消费者不能做员工操作 ---');
  const myOrders = await c('GET', '/trade/orders');
  const no = myOrders.data && myOrders.data[0] && myOrders.data[0].orderNo;
  if (no) {
    show(`推进订单 ${no}`, await c('POST', `/trade/orders/${no}/advance?target=LAB`), 403);
    show(`取镜核销 ${no}`, await c('POST', `/trade/orders/${no}/pickup?code=XXXXXX`), 403);
  }

  console.log('\n--- 门店范围 ---');
  show('sales01 查本店订单', await s('GET', '/trade/orders?storeId=1'), 0);
  show('sales01 查别店订单 storeId=2', await s('GET', '/trade/orders?storeId=2'), 403);
  show('sales01 查审计日志', await s('GET', '/user/audit/list'), 403);
  show('sales01 查账号列表（店长/总部才可）', await s('GET', '/user/admin/users'), 403);
  show('店长查本店账号列表', await m('GET', '/user/admin/users'), 0);
  show('店长跨店入库 storeId=2', await m('POST', '/inventory/inbound', {
    skuId: 1, storeId: 2, qty: 1, bizNo: 'AUTHZ-CROSS-INBOUND'
  }), 403);
  show('员工查号源明细（门店岗位可）', await s('GET', '/store/slots?optometristId=1&date=2099-01-01'), 0);

  console.log('\n--- 加工工序职责分离（lab01 / qc01）---');
  const labs = await m('GET', '/trade/lab/list');
  const labNo = labs.data && labs.data[0] && labs.data[0].labNo;
  const labDetail = labNo ? await m('GET', `/trade/lab/${labNo}`) : null;
  const labStatus = labDetail && labDetail.data && labDetail.data.lab && labDetail.data.lab.status;
  if (labNo && labStatus !== 'DONE') {
    const nodes = (labDetail.data && labDetail.data.nodes) || [];
    const currentNode = (labDetail.data && labDetail.data.lab && labDetail.data.lab.currentSeq) || 0;
    const nextCode = nodes[currentNode] && nodes[currentNode].nodeCode;
    const expectLab = nextCode === 'QC' ? 403 : 0;   // LAB 不能点掉质检节点
    const expectQc = nextCode === 'QC' ? 0 : 403;    // QC 只能点质检节点
    show(`lab01 推进工序 ${nextCode || '—'}`, await lb('POST', `/trade/lab/${labNo}/advance`), expectLab);
    show(`qc01 推进工序 ${nextCode || '—'}`, await q('POST', `/trade/lab/${labNo}/advance`), expectQc);
  } else {
    console.log('（无进行中的加工单，跳过工序职责分离用例）');
  }

  console.log('\n--- admin 全通 ---');
  show('admin 查任意会员', await a('GET', '/user/member/2'), 0);
  show('admin 查任意门店订单', await a('GET', '/trade/orders?storeId=2'), 0);
  show('admin 查审计日志', await a('GET', '/user/audit/list?limit=3'), 0);
  show('admin 查待复核处方', await a('GET', '/store/optometry/review/pending'), 0);
  show('admin 查角色列表（平台治理）', await a('GET', '/user/roles'), 0);
  show('admin 查全部菜单', await a('GET', '/user/roles/menus'), 0);
  show('admin 查角色菜单授权', await a('GET', '/user/roles/2/menus'), 0);
  show('admin 修改 SYS_ADMIN 角色菜单（应只读保护）', await a('PUT', '/user/roles/1/menus', { menuIds: [] }), 403);

  console.log(failed === 0 ? '\n全部通过' : `\n${failed} 项失败`);
  process.exit(failed === 0 ? 0 : 1);
})();
