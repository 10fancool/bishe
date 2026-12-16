/**
 * 多门店演示数据补齐（stores 2 / 3，可重复执行）
 *
 * 背景：demo.js 的主链路只围绕 1 号店（中华城），2 号店（SM广场）只有零星号源，
 * 3 号店（集美万达）几乎没有验光单/订单，所以切到别的门店看工作台是空的。
 * 这个脚本把「号源 → 预约 → 验光建档 → 处方复核 → 下单 → 支付 → 加工 → 取镜
 * → 镜架调修 → 敏感访问审批」在每家门店各跑一遍，让三端切门店都有内容可演示。
 *
 * 用法：
 *   node deploy/seed/stores.js                 # 默认补 2、3 号店
 *   STORES=1,2,3 node deploy/seed/stores.js    # 也可以带上 1 号店
 *
 * 幂等策略与 demo.js 一致：批量号源按 (验光师,日期,开始时间) 去重；
 * 预约/订单/调修/审批工单用固定 requestId 或业务单号；验光单当天已有则复用；
 * 支付/推进/核销对"已处理"类错误容错。
 *
 * 额外会员：2、3 号店会员太少（3 号店原本只有 1 位），脚本会用注册接口建 2~3 位
 * 新会员，再用 MySQL 把会员与账号归属到对应门店（会员列表按门店过滤，必须绑店）。
 * 需要本机 mysql 客户端，路径可用 MYSQL_EXE 覆盖；找不到就跳过这一步。
 */

const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

const BASE = process.env.API_BASE || 'http://127.0.0.1:8080/api';
const MYSQL_EXE = process.env.MYSQL_EXE || 'E:\\code\\mysql\\server\\bin\\mysql.exe';
const MYSQL_USER = process.env.MYSQL_USER || 'root';
const MYSQL_PASSWORD = process.env.MYSQL_PASSWORD;

function localDate(d) {
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

const TODAY = process.env.DEMO_DATE || localDate(new Date());
const TARGETS = (process.env.STORES || '2,3').split(',').map((s) => Number(s.trim())).filter(Boolean);

/** 给会员偏少的门店补几位顾客（新注册密码 12345678；历史账号仍兼容 123456） */
const EXTRA_MEMBERS = {
  2: [{ phone: '13900139001', name: '林嘉禾' }],
  3: [
    { phone: '13900139002', name: '许安然' },
    { phone: '13900139003', name: '蔡明轩' }
  ]
};

/** 每个门店的演示脚本：账号、会员、验光师、处方风格 */
const PLAN = {
  1: {
    name: '中华城店',
    manager: 'manager01',
    opto: 'opto01',
    lab: 'lab01',
    sales: 'sales01',
    members: ['customer01', 'customer02'],
    // 老花 / 中老年渐进，与 2、3 号店的青少年场景区分开
    rx: [
      { odSph: -1.25, odCyl: -0.5, odAxis: 90, osSph: -1.5, osCyl: -0.75, osAxis: 85, examType: 'PHOROPTER', remark: '演示数据：中老年渐进多焦点' },
      { odSph: -2.0, odCyl: -1.0, odAxis: 175, osSph: -2.25, osCyl: -1.25, osAxis: 5, examType: 'SUBJECTIVE', remark: '演示数据：散光矫正' }
    ]
  },
  2: {
    name: 'SM广场店',
    manager: 'manager02',
    opto: 'opto02',
    lab: 'gaocheng',
    sales: 'sales02',
    members: ['chenyufan', 'zhaojiayi', '13900139001'],
    // 青少年近视防控
    rx: [
      { odSph: -3.25, odCyl: -0.75, odAxis: 180, osSph: -3.0, osCyl: -0.5, osAxis: 170, examType: 'PHOROPTER', remark: '演示数据：青少年近视防控' },
      { odSph: -6.5, odCyl: -1.25, odAxis: 15, osSph: -6.0, osCyl: -1.0, osAxis: 165, examType: 'SUBJECTIVE', remark: '演示数据：高度近视，进高风险复核' }
    ]
  },
  3: {
    name: '集美万达店',
    manager: 'manager03',
    opto: 'opto03',
    lab: 'pengbo',
    sales: 'sales03',
    members: ['suwanqing', '13900139002', '13900139003'],
    // 高度散光 / 视疲劳
    rx: [
      { odSph: -4.75, odCyl: -2.0, odAxis: 100, osSph: -4.25, osCyl: -1.75, osAxis: 80, examType: 'PHOROPTER', remark: '演示数据：高度散光配镜' },
      { odSph: -2.75, odCyl: -0.5, odAxis: 5, osSph: -2.5, odCyl: -0.25, osAxis: 175, examType: 'RETINOSCOPY', remark: '演示数据：办公视疲劳' }
    ]
  }
};

const report = { time: new Date().toISOString(), base: BASE, date: TODAY, stores: {}, failures: [] };
let currentToken = '';

function log(msg) { console.log(`  ${msg}`); }
function step(name, detail) {
  console.log(`[OK] ${name}${detail ? ` — ${detail}` : ''}`);
  report.steps = report.steps || [];
  report.steps.push({ name, detail });
}
function fail(name, err) {
  const msg = err?.message || String(err);
  report.failures.push({ name, message: msg });
  console.error(`[FAIL] ${name} — ${msg}`);
}

async function req(method, p, body, token = currentToken) {
  const res = await fetch(BASE + p, {
    method,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      ...(token ? { Authorization: `Bearer ${token}` } : {})
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  let payload = null;
  try { payload = await res.json(); } catch { throw new Error(`${method} ${p} 返回非 JSON（HTTP ${res.status}）`); }
  if (!res.ok || (payload && payload.code !== 0)) {
    const err = new Error(payload?.msg || `HTTP ${res.status}`);
    err.code = payload?.code ?? res.status;
    throw err;
  }
  return payload.data;
}

async function tryReq(method, p, body, token) {
  try {
    return await req(method, p, body, token);
  } catch (e) {
    if (/已|重复|存在|不允许|状态|不能/.test(e.message)) return null;
    throw e;
  }
}

async function login(username) {
  return req('POST', '/user/login', { username, password: '123456' }, '');
}

function dateAdd(days) {
  const d = new Date(`${TODAY}T00:00:00`);
  d.setDate(d.getDate() + days);
  return localDate(d);
}

function round2(n) {
  return Math.round(n * 100) / 100;
}

/** 直接调 mysql 客户端改归属：会员列表按 store_id 过滤，注册接口不带门店，只能这样补绑 */
function runSql(sql) {
  if (!MYSQL_PASSWORD) return { ok: false, reason: '未设置 MYSQL_PASSWORD 环境变量' };
  if (!fs.existsSync(MYSQL_EXE)) return { ok: false, reason: `找不到 mysql 客户端：${MYSQL_EXE}` };
  try {
    execFileSync(MYSQL_EXE, [`-u${MYSQL_USER}`, `-p${MYSQL_PASSWORD}`, '--default-character-set=utf8mb4', '-e', sql], {
      stdio: 'pipe'
    });
    return { ok: true };
  } catch (e) {
    return { ok: false, reason: String(e.stderr || e.message).split('\n')[0] };
  }
}

/**
 * 给会员偏少的门店补顾客：注册 → 绑定门店。
 *
 * 两条安全约定，避免误伤既有会员：
 *   1) 只在「账号还没有门店归属」时才绑店，已有门店的会员一律不动；
 *   2) 手机号已被占用（注册报"已注册"）时走登录确认，若该会员已有门店就直接跳过。
 */
async function ensureExtraMembers() {
  const bound = [];
  for (const [key, list] of Object.entries(EXTRA_MEMBERS)) {
    const storeId = Number(key);
    if (!TARGETS.includes(storeId)) continue;
    for (const m of list) {
      let account = null;
      let fresh = false;
      try {
        account = await req('POST', '/user/register', { phone: m.phone, password: '12345678', name: m.name }, '');
        fresh = true;
        log(`新会员注册：${m.name}（${m.phone}）memberId=${account.memberId}`);
      } catch {
        let loginError = null;
        for (const password of ['123456', '12345678']) {
          try {
            account = await req('POST', '/user/login', { username: m.phone, password }, '');
            loginError = null;
            break;
          } catch (e) {
            loginError = e;
          }
        }
        if (!account) {
          fail(`注册会员 ${m.phone}`, loginError);
          continue;
        }
        if (account.storeId != null) {
          log(`手机号 ${m.phone} 已是门店 ${account.storeId} 的会员，跳过（不改动既有归属）`);
          continue;
        }
      }
      const r = runSql(
        `UPDATE ml_user.member SET store_id=${storeId} WHERE phone='${m.phone}' AND store_id IS NULL;` +
          `UPDATE ml_user.sys_user SET store_id=${storeId} WHERE username='${m.phone}' AND store_id IS NULL;`
      );
      if (r.ok) bound.push(`${m.name}→门店${storeId}${fresh ? '' : '（复用未绑店账号）'}`);
      else log(`会员 ${m.phone} 绑定门店 ${storeId} 失败：${r.reason}（会员列表会按原门店过滤）`);
    }
  }
  if (bound.length) step('补会员并绑定门店', bound.join('、'));
  return bound.length;
}

/** 镜架调修：每家门店三张单，分别落在 待受理 / 处理中 / 已完成 */
async function seedRepairs({ storeId, plan, sales, member }) {
  const items = [
    { type: '镜架变形', state: 'PROCESSING', desc: '顾客反馈佩戴后镜腿外扩，需回炉调整镜腿张角与鼻托位置' },
    { type: '螺丝松动', state: 'DONE', desc: '左侧桩头螺丝松动，已更换备用螺丝并加固，顾客当场取回' },
    { type: '鼻托更换', state: 'PENDING', desc: '硅胶鼻托老化发黄，申请更换同型号鼻托' }
  ];
  const handler = sales.realName || plan.sales;
  for (const it of items) {
    const created = await tryReq(
      'POST',
      '/trade/repair',
      {
        storeId,
        memberId: member.memberId,
        orderNo: null,
        type: it.type,
        description: it.desc,
        requestId: `stores-${TODAY}-repair-${storeId}-${it.type}`,
        delegationReason: '顾客到店反馈，店员代客建单'
      },
      sales.token
    );
    if (!created) continue;
    if (it.state !== 'PENDING') {
      const reply = it.state === 'DONE' ? '已调整完毕，顾客当场取回' : '已登记受理，预计 2 个工作日完成';
      await tryReq(
        'POST',
        `/trade/repair/${created.id}/handle?status=${it.state}` +
          `&handler=${encodeURIComponent(handler)}&reply=${encodeURIComponent(reply)}`,
        undefined,
        sales.token
      );
    }
    step(`${plan.name} 镜架调修`, `${created.repairNo || created.id} ${it.type} -> ${it.state}`);
  }
}

/** 敏感访问工单：总部提交，本店店长批一张、留一张待审批 */
async function seedAccessRequests({ storeId, plan, manager, adminToken, examId }) {
  if (!examId) return;
  const tickets = [
    { no: `SUP-${TODAY.replace(/-/g, '')}-${storeId}A`, reason: '顾客来电核对配镜处方，需临时查看验光单', minutes: 30, approve: true },
    { no: `SUP-${TODAY.replace(/-/g, '')}-${storeId}B`, reason: '总部质检抽查处方合规性，仅查看不复核', minutes: 60, approve: false }
  ];
  for (const t of tickets) {
    const created = await tryReq(
      'POST',
      '/user/access-requests',
      { targetType: 'OPTOMETRY', targetId: examId, storeId, ticketNo: t.no, reason: t.reason, minutes: t.minutes },
      adminToken
    );
    if (!created) {
      step(`${plan.name} 敏感访问工单`, `${t.no} 已存在，跳过`);
      continue;
    }
    if (t.approve) {
      await tryReq(
        'POST',
        `/user/access-requests/${created.id}/approve?comment=${encodeURIComponent('门店核实工单无误，同意临时查看')}`,
        undefined,
        manager.token
      );
    }
    step(`${plan.name} 敏感访问工单`, `${t.no} -> ${t.approve ? 'APPROVED' : 'PENDING'}`);
  }
}

async function seedStore(storeId, adminToken) {
  const plan = PLAN[storeId];
  if (!plan) throw new Error(`没有为门店 ${storeId} 定义演示脚本`);

  console.log(`\n--- 门店 ${storeId}：${plan.name} ---`);
  const manager = await login(plan.manager);
  const opto = await login(plan.opto);
  const lab = await login(plan.lab);
  const sales = await login(plan.sales);
  const members = [];
  for (const u of plan.members) {
    const m = await login(u);
    if (m.memberId) members.push({ account: u, token: m.token, memberId: m.memberId });
  }
  if (!members.length) throw new Error(`门店 ${storeId} 没有可用的会员账号`);
  step(`${plan.name} 登录`, `${plan.manager}/${plan.opto}/${plan.lab}/${plan.sales} + 会员 ${members.map((m) => m.account).join(',')}`);

  const result = { storeId, name: plan.name, slots: 0, appointments: [], exams: [], orders: [] };

  // ---------- 1. 号源：本店全部验光师，未来 7 天 ----------
  const optos = (await req('GET', `/store/${storeId}/optometrists`, undefined, manager.token)) || [];
  if (!optos.length) throw new Error(`门店 ${storeId} 没有验光师`);
  const templates = [
    { startTime: '09:00', endTime: '09:30', capacity: 2 },
    { startTime: '09:30', endTime: '10:00', capacity: 2 },
    { startTime: '10:00', endTime: '10:30', capacity: 2 },
    { startTime: '10:30', endTime: '11:00', capacity: 2 },
    { startTime: '14:00', endTime: '14:30', capacity: 2 },
    { startTime: '14:30', endTime: '15:00', capacity: 2 },
    { startTime: '15:00', endTime: '15:30', capacity: 2 },
    { startTime: '16:00', endTime: '16:30', capacity: 2 }
  ];
  let created = 0;
  for (const o of optos.slice(0, 3)) {
    const r = await tryReq(
      'POST',
      '/store/slots/batch',
      { storeId, optometristId: o.id, dateFrom: dateAdd(1), dateTo: dateAdd(7), templates },
      manager.token
    );
    if (r) created += Number(r.created || 0);
  }
  result.slots = created;
  step(`${plan.name} 生成号源`, `验光师 ${Math.min(3, optos.length)} 位 × 7 天 × 8 个时段，新增 ${created} 个`);

  // ---------- 2. 预约 + 到店核销 ----------
  const visitDate = dateAdd(1);
  const mainOpto = optos[0];
  for (let i = 0; i < members.length; i += 1) {
    const m = members[i];
    const slots = (await req('GET', `/store/public/slots?optometristId=${mainOpto.id}&date=${visitDate}`, undefined, '')) || [];
    const free = slots.filter((s) => s.state === 'AVAILABLE');
    const slot = free[i] || free[0];
    const appt = await tryReq(
      'POST',
      '/store/appointments',
      { memberId: m.memberId, storeId, optometristId: mainOpto.id, slotId: slot?.id, requestId: `stores-${TODAY}-appt-${storeId}-${m.account}` },
      m.token
    );
    if (appt) {
      result.appointments.push(appt.appointmentNo);
      if (i === 0) {
        await tryReq('POST', `/store/appointments/${appt.id}/checkin`, undefined, sales.token);
        step(`${plan.name} 预约并到店核销`, `${appt.appointmentNo} ${appt.appointDate} ${appt.startTime} -> ARRIVED`);
      } else {
        step(`${plan.name} 预约`, `${appt.appointmentNo} ${appt.appointDate} ${appt.startTime}`);
      }
    }
  }

  // ---------- 3. 验光建档（含一条高风险进复核） ----------
  const exams = [];
  for (let i = 0; i < members.length; i += 1) {
    const m = members[i];
    const rx = plan.rx[i % plan.rx.length];
    const existing = (await req('GET', `/store/optometry/member/${m.memberId}`, undefined, opto.token)) || [];
    const today = existing.find((r) => r.examDate === TODAY && Number(r.storeId) === storeId);
    if (today) {
      exams.push(today);
      step(`${plan.name} 复用语光单`, `${today.recordNo}`);
      continue;
    }
    const payload = {
      memberId: m.memberId,
      storeId,
      optometristId: mainOpto.id,
      examDate: TODAY,
      odVa: '1.0',
      osVa: '1.0',
      pd: 62 + i,
      pdOd: 31 + i,
      pdOs: 31,
      phOd: 23,
      phOs: 23,
      iopOd: 16,
      iopOs: 15,
      ...rx
    };
    const created = await req('POST', '/store/optometry', payload, opto.token);
    exams.push(created);
    step(`${plan.name} 验光建档`, `${created.recordNo} 风险=${created.riskLevel} 复核=${created.reviewStatus}`);
  }
  result.exams = exams.map((e) => ({ id: e.id, recordNo: e.recordNo, risk: e.riskLevel, review: e.reviewStatus }));

  // 历史验光单：让顾客端「屈光趋势」有前值可比（-90 天 / -30 天）
  if (members[0]) {
    for (const [offset, delta] of [[-90, 0.5], [-30, 0.25]]) {
      const d = dateAdd(offset);
      const list = (await req('GET', `/store/optometry/member/${members[0].memberId}`, undefined, opto.token)) || [];
      if (list.some((r) => r.examDate === d && Number(r.storeId) === storeId)) continue;
      const base = plan.rx[0];
      const hist = await tryReq(
        'POST',
        '/store/optometry',
        {
          memberId: members[0].memberId,
          storeId,
          optometristId: mainOpto.id,
          examDate: d,
          odSph: round2(base.odSph + delta),
          odCyl: base.odCyl,
          odAxis: base.odAxis,
          osSph: round2(base.osSph + delta),
          osCyl: base.osCyl,
          osAxis: base.osAxis,
          odVa: '0.9',
          osVa: '0.9',
          pd: 63,
          pdOd: 31.5,
          pdOs: 31.5,
          phOd: 23,
          phOs: 23,
          iopOd: 15,
          iopOs: 15,
          examType: base.examType,
          remark: `演示数据：历史验光（${d}）`
        },
        opto.token
      );
      if (hist) step(`${plan.name} 历史验光单`, `${hist.recordNo} ${d}`);
    }
  }

  // 高风险（或 PENDING）的处方由本店店长复核
  for (const e of exams) {
    if (e.reviewStatus !== 'PENDING') continue;
    await tryReq(
      'POST',
      `/store/optometry/${e.id}/review?pass=true&remark=${encodeURIComponent('门店数据补齐：复核通过')}`,
      undefined,
      manager.token
    );
    step(`${plan.name} 店长复核`, `#${e.id} -> APPROVED`);
  }

  // 额外留一条高风险、未复核的处方，让「处方复核」页面在每家门店都有样本
  const leftoverMember = members[members.length - 1];
  const leftoverDate = dateAdd(-1);
  const leftoverRemark = `演示数据：待复核样本（${leftoverDate}）`;
  try {
    const list = (await req('GET', `/store/optometry/member/${leftoverMember.memberId}`, undefined, opto.token)) || [];
    if (!list.some((r) => String(r.remark || '').includes('待复核样本'))) {
      const pending = await tryReq(
        'POST',
        '/store/optometry',
        {
          memberId: leftoverMember.memberId,
          storeId,
          optometristId: mainOpto.id,
          examDate: leftoverDate,
          odSph: -7.5,
          odCyl: -1.5,
          odAxis: 10,
          osSph: -7.0,
          osCyl: -1.25,
          osAxis: 170,
          odVa: '0.8',
          osVa: '0.8',
          pd: 63,
          pdOd: 31.5,
          pdOs: 31.5,
          phOd: 23,
          phOs: 23,
          iopOd: 16,
          iopOs: 16,
          examType: 'SUBJECTIVE',
          remark: leftoverRemark
        },
        opto.token
      );
      if (pending) step(`${plan.name} 待复核处方`, `${pending.recordNo} 风险=${pending.riskLevel} 复核=${pending.reviewStatus}`);
    }
  } catch (e) {
    log(`待复核样本跳过：${e.message}`);
  }

  // ---------- 4. 下单 ----------
  const products = (await req('GET', '/trade/public/products', undefined, '')) || [];
  const frames = products.filter((p) => p.category === 'FRAME' && p.skus?.length);
  const lenses = products.filter((p) => p.category === 'LENS' && p.skus?.length);
  if (!frames.length || !lenses.length) throw new Error('商品种子缺失');
  // 每个门店错开选品，避免三店画面完全一样
  const frame = frames[(storeId * 2) % frames.length];
  const lens = lenses[(storeId * 3) % lenses.length];
  const items = [
    { skuId: frame.skus[0].skuId, qty: 1 },
    { skuId: lens.skus[0].skuId, qty: 1 }
  ];

  // 下单会锁库存：先把本店主推 SKU 的可用量补到 30，避免「库存不足」中断脚本
  for (const sku of [frame.skus[0], lens.skus[0]]) {
    const inv = await req('GET', `/inventory/sku/${sku.skuId}?storeId=${storeId}`, undefined, manager.token);
    const avail = Number(inv?.qty || 0) - Number(inv?.locked || 0);
    if (avail >= 10) continue;
    const qty = 30 - avail;
    await tryReq(
      'POST',
      '/inventory/inbound',
      { skuId: sku.skuId, storeId, qty, bizNo: `SEED-${TODAY}-${storeId}-${sku.skuId}`, skuName: sku.spec },
      manager.token
    );
    step(`${plan.name} 库存补货`, `SKU ${sku.skuId}（${sku.spec}）+${qty}`);
  }

  const orders = [];
  for (let i = 0; i < members.length && i < exams.length; i += 1) {
    const m = members[i];
    const exam = exams[i];
    if (!exam) continue;
    const created = await tryReq(
      'POST',
      '/trade/orders',
      {
        storeId,
        memberId: m.memberId,
        prescriptionId: exam.id,
        lensType: i === 0 ? 'STOCK' : 'CUSTOM',
        pickupType: 'STORE',
        requestId: `stores-${TODAY}-order-${storeId}-${m.account}`,
        items
      },
      m.token
    );
    if (created) orders.push({ order: created, owner: m });
  }

  // 再补两单：一单停在「待审核」，一单推进到「加工中」，让工作台四个状态都有样本
  if (members[0] && exams[0]) {
    for (const [kind, status] of [['audit', 'PENDING_AUDIT'], ['lab', 'PENDING_LAB']]) {
      const created = await tryReq(
        'POST',
        '/trade/orders',
        {
          storeId,
          memberId: members[0].memberId,
          prescriptionId: exams[0].id,
          lensType: kind === 'audit' ? 'CUSTOM' : 'STOCK',
          pickupType: 'STORE',
          requestId: `stores-${TODAY}-order-${storeId}-${kind}`,
          items
        },
        members[0].token
      );
      if (!created) continue;
      if (status === 'PENDING_LAB') {
        await tryReq('POST', `/trade/orders/${created.orderNo}/audit?pass=true&remark=${encodeURIComponent('门店数据补齐：审核通过')}`, undefined, manager.token);
        await tryReq('POST', `/trade/orders/${created.orderNo}/pay`, undefined, members[0].token);
        // 只推进前两道工序，停在「加工中」
        for (let k = 0; k < 2; k += 1) {
          const labs = (await req('GET', `/trade/lab/by-order/${created.orderNo}`, undefined, lab.token)) || [];
          if (!labs[0]) break;
          await tryReq('POST', `/trade/lab/${labs[0].labNo}/advance`, undefined, lab.token);
        }
      }
      const d = await req('GET', `/trade/orders/${created.orderNo}`, undefined, members[0].token);
      step(`${plan.name} 补充订单`, `${created.orderNo} -> ${d.order.status}`);
      result.orders.push({ orderNo: created.orderNo, status: d.order.status });
    }
  }

  // ---------- 5. 审核 / 支付 / 加工 / 取镜 ----------
  for (let i = 0; i < orders.length; i += 1) {
    const { order, owner } = orders[i];
    let detail = await req('GET', `/trade/orders/${order.orderNo}`, undefined, owner.token);

    if (i === 0) {
      // 第一单推进到「待取镜」
      if (detail.order.status === 'PENDING_AUDIT') {
        await req('POST', `/trade/orders/${order.orderNo}/audit?pass=true&remark=${encodeURIComponent('门店数据补齐：审核通过')}`, undefined, manager.token);
        detail = await req('GET', `/trade/orders/${order.orderNo}`, undefined, owner.token);
      }
      if (detail.order.status === 'PENDING_PAY') {
        await req('POST', `/trade/orders/${order.orderNo}/pay`, undefined, owner.token);
      }
      for (let k = 0; k < 10; k += 1) {
        const labs = (await req('GET', `/trade/lab/by-order/${order.orderNo}`, undefined, lab.token)) || [];
        const labRec = labs[0];
        if (!labRec) break;
        const full = await req('GET', `/trade/lab/${labRec.labNo}`, undefined, lab.token);
        const pending = (full.nodes || []).find((n) => n.status === 'PENDING');
        if (!pending) break;
        await tryReq('POST', `/trade/lab/${labRec.labNo}/advance`, undefined, lab.token);
      }
      const after = await req('GET', `/trade/orders/${order.orderNo}`, undefined, owner.token);
      step(`${plan.name} 订单推进到待取镜`, `${order.orderNo} -> ${after.order.status} 取镜码=${after.order.pickupCode || '—'}`);
      result.orders.push({ orderNo: order.orderNo, status: after.order.status });
    } else {
      // 第二单停在「待支付」，演示顾客端支付按钮；第三单留「待审核」
      if (i === 1 && detail.order.status === 'PENDING_AUDIT') {
        await req('POST', `/trade/orders/${order.orderNo}/audit?pass=true&remark=${encodeURIComponent('门店数据补齐：审核通过，等待顾客支付')}`, undefined, manager.token);
        detail = await req('GET', `/trade/orders/${order.orderNo}`, undefined, owner.token);
      }
      step(`${plan.name} 订单状态`, `${order.orderNo} -> ${detail.order.status}`);
      result.orders.push({ orderNo: order.orderNo, status: detail.order.status });
    }
  }

  // 已有「待取镜」订单的话，挑一单用店员核销，做出「已取镜」样本
  const list = (await req('GET', '/trade/orders', undefined, sales.token)) || [];
  const pickupable = list.find((o) => o.status === 'PENDING_PICKUP');
  if (pickupable) {
    const full = await req('GET', `/trade/orders/${pickupable.orderNo}`, undefined, sales.token);
    if (full?.order?.pickupCode) {
      await tryReq('POST', `/trade/orders/${pickupable.orderNo}/pickup?code=${full.order.pickupCode}`, undefined, sales.token);
      const done = await req('GET', `/trade/orders/${pickupable.orderNo}`, undefined, sales.token);
      step(`${plan.name} 取镜核销`, `${pickupable.orderNo} -> ${done.order.status}`);
      result.orders.push({ orderNo: pickupable.orderNo, status: done.order.status });
    }
  }

  // ---------- 6. 镜架调修 + 敏感访问审批 ----------
  await seedRepairs({ storeId, plan, sales, member: members[0] });
  await seedAccessRequests({ storeId, plan, manager, adminToken, examId: exams[0]?.id });

  report.stores[storeId] = result;
  return result;
}

(async () => {
  console.log(`\n=== 多门店演示数据补齐 ${TODAY} @ ${BASE} ===`);
  let adminToken = '';
  try {
    adminToken = (await login('admin')).token;
  } catch (e) {
    fail('登录 admin', e);
  }
  try {
    await ensureExtraMembers();
  } catch (e) {
    fail('补会员', e);
  }
  for (const s of TARGETS) {
    try {
      await seedStore(s, adminToken);
    } catch (e) {
      fail(`门店 ${s}`, e);
    }
  }
  const out = path.join(__dirname, '..', '..', 'evidence', 'multi-store-seed.json');
  fs.mkdirSync(path.dirname(out), { recursive: true });
  fs.writeFileSync(out, JSON.stringify(report, null, 2), 'utf8');
  console.log('\n=== 汇总 ===');
  for (const [id, r] of Object.entries(report.stores)) {
    console.log(`门店 ${id} ${r.name}: 新增号源 ${r.slots}，预约 ${r.appointments.length}，验光单 ${r.exams.length}，订单 ${r.orders.length}`);
  }
  if (report.failures.length) {
    console.error(`\n有 ${report.failures.length} 处失败`);
    process.exitCode = 1;
  } else {
    console.log('\n全部通过');
  }
})();
