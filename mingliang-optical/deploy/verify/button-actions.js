/**
 * 按钮动作运行时验证
 *
 * 目标：把三端界面上的按钮，按其真实调用方式打一遍后端，
 * 验证「接口存在 / 入参字段被接受 / 当前角色有权限 / 副作用符合预期」。
 *
 * 与 button-scan.js 的关系：
 *   button-scan 负责「静态盘点」——有哪些按钮、调用哪个 api 方法；
 *   本脚本负责「动态验证」——这些动作打到后端能不能成。
 *
 * 用法：node deploy/verify/button-actions.js
 * 前置：6 个服务已启动；可先跑 deploy/seed/demo.js
 * 输出：evidence/button-actions-result.json
 *
 * 说明：脚本会创建一个临时会员与一条验收商品/券，并尽量把状态复原；
 *       商品与券没有删除接口，会以「已下架/已停用」形式留在库里，属预期。
 */

const fs = require('fs')
const path = require('path')

const BASE = process.env.API_BASE || 'http://127.0.0.1:8080/api'
const STAMP = Date.now().toString().slice(-8)
const TEMP_PHONE = `139${STAMP}`

const results = []
const tokens = {}

function localDate(d) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}
const TODAY = localDate(new Date())
function dateAdd(days) {
  const d = new Date(`${TODAY}T00:00:00`)
  d.setDate(d.getDate() + days)
  return localDate(d)
}

async function call(method, p, body, token, isForm = false) {
  const headers = {}
  if (!isForm) headers['Content-Type'] = 'application/json; charset=utf-8'
  if (token) headers.Authorization = `Bearer ${token}`
  const res = await fetch(BASE + p, {
    method,
    headers,
    body: body === undefined ? undefined : isForm ? body : JSON.stringify(body)
  })
  let payload = null
  try {
    payload = await res.json()
  } catch {
    payload = null
  }
  return { http: res.status, code: payload?.code, msg: payload?.msg, data: payload?.data }
}

async function login(username, password = '123456') {
  const r = await call('POST', '/user/login', { username, password }, '')
  if (r.code !== 0) throw new Error(`登录失败 ${username}: ${r.msg}`)
  return r.data
}

/** 记录一条按钮动作的验证结果；fn 返回 {ok, detail} 或抛错 */
async function action(id, label, role, expect, fn) {
  try {
    const out = (await fn()) || {}
    const ok = out.ok !== false
    results.push({ id, label, role, expect, ok, detail: out.detail || '' })
    console.log(`${ok ? 'PASS' : 'FAIL'}  [${id}] ${label}${out.detail ? ` — ${out.detail}` : ''}`)
  } catch (e) {
    results.push({ id, label, role, expect, ok: false, detail: e.message })
    console.error(`FAIL  [${id}] ${label} — ${e.message}`)
  }
}

function expectOk(r, what) {
  if (r.code !== 0) throw new Error(`${what}: code=${r.code} msg=${r.msg}`)
  return r.data
}

function expectDenied(r, what) {
  if (!(r.http === 403 || r.code === 403)) throw new Error(`${what}: 期望 403，实际 http=${r.http} code=${r.code}`)
  return true
}

async function main() {
  console.log(`\n=== 按钮动作验证 ${TODAY} / 临时手机号 ${TEMP_PHONE} ===\n`)

  // ---------- 前置：登录 ----------
  const admin = await login('admin')
  const manager = await login('manager01')
  const opto = await login('opto01')
  const sales = await login('sales01')
  const customer = await login('customer01')
  tokens.admin = admin.token
  tokens.manager = manager.token
  tokens.opto = opto.token
  tokens.sales = sales.token
  tokens.customer = customer.token
  console.log('前置：admin / manager01 / opto01 / sales01 / customer01 登录成功\n')

  // ---------- 门店与号源 ----------
  const stores = expectOk(await call('GET', '/store/list', undefined, manager.token), '门店列表')
  const store1 = stores[0]?.id || 1
  const optos = expectOk(await call('GET', `/store/${store1}/optometrists`, undefined, manager.token), '门店验光师')
  if (!optos.length) throw new Error('门店没有验光师，无法继续')
  const optoMain = optos[0]

  await action('CON-01', '门店列表查询', 'manager', '200', async () => {
    const r = await call('GET', '/store/list', undefined, manager.token)
    expectOk(r, '门店列表')
    return { detail: `${r.data.length} 家` }
  })

  await action('CON-02', '批量生成号源（店铺端/管理端）', 'manager', '200', async () => {
    const r = await call(
      'POST',
      '/store/slots/batch',
      { storeId: store1, optometristId: optoMain.id, dateFrom: dateAdd(1), dateTo: dateAdd(3), templates: [{ startTime: '20:00', endTime: '20:30', capacity: 3 }] },
      manager.token
    )
    const d = expectOk(r, '生成号源')
    return { detail: `created=${d.created} skipped=${d.skipped}` }
  })

  const pubSlots = expectOk(
    await call('GET', `/store/public/slots?optometristId=${optoMain.id}&date=${dateAdd(1)}`, undefined, ''),
    '游客号源'
  )
  const available = (pubSlots || []).filter((s) => s.state === 'AVAILABLE')

  // ---------- 临时会员：走顾客端全部动作 ----------
  const reg = expectOk(await call('POST', '/user/register', { phone: TEMP_PHONE, password: '12345678', name: '按钮验收' }, ''), '临时会员注册')
  const tempToken = reg.token
  const tempMember = reg.memberId
  console.log(`临时会员 memberId=${tempMember} 注册成功（对应顾客端「注册并登录」按钮）\n`)

  await action('CUS-01', '预约（选号源→提交）', 'customer', '200', async () => {
    if (!available[0]) throw new Error('没有可用号源')
    const r = await call('POST', '/store/appointments', { memberId: tempMember, storeId: store1, optometristId: optoMain.id, slotId: available[0].id, requestId: `btn-${STAMP}-a1` }, tempToken)
    const d = expectOk(r, '创建预约')
    return { detail: d.appointmentNo }
  })

  const myAppts = expectOk(await call('GET', `/store/appointments/my?memberId=${tempMember}`, undefined, tempToken), '我的预约')
  const myAppt = (myAppts || [])[0]

  await action('CUS-02', '预约改期', 'customer', '200', async () => {
    const target = available[1] || available[0]
    const r = await call('POST', `/store/appointments/${myAppt.id}/reschedule`, { slotId: target.id, reason: '按钮验收改期' }, tempToken)
    expectOk(r, '改期')
    return { detail: `slot=${target.id}` }
  })

  await action('CON-03', '后台预约列表', 'sales', '200', async () => {
    const r = await call('GET', `/store/appointments?date=${dateAdd(1)}`, undefined, sales.token)
    const d = expectOk(r, '预约列表')
    return { detail: `${d.length} 条` }
  })

  await action('CUS-03', '取消预约', 'customer', '200', async () => {
    const r = await call('POST', `/store/appointments/${myAppt.id}/cancel?memberId=${tempMember}`, undefined, tempToken)
    expectOk(r, '取消预约')
    return { detail: '已取消并回补号源' }
  })

  // ---------- 验光与处方 ----------
  const exam = expectOk(
    await call(
      'POST',
      '/store/optometry',
      {
        memberId: tempMember,
        storeId: store1,
        optometristId: optoMain.id,
        examDate: TODAY,
        odSph: -7.0,
        odCyl: -1.0,
        odAxis: 180,
        osSph: -6.5,
        osCyl: -1.5,
        osAxis: 170,
        pdOd: 32.5,
        pdOs: 31.5,
        examType: 'PHOROMETER',
        remark: '按钮验收：高风险处方'
      },
      opto.token
    ),
    '提交验光单'
  )

  await action('CON-04', '提交验光单（高风险进复核）', 'opto', '200', async () => ({
    detail: `${exam.recordNo} risk=${exam.riskLevel} review=${exam.reviewStatus}`
  }))

  await action('CON-05', '保存验光草稿', 'opto', '200', async () => {
    const r = await call('POST', '/store/optometry/drafts', { memberId: tempMember, storeId: store1, examDate: TODAY, odSph: -1.0, osSph: -1.0, examType: 'COMPUTER', remark: '草稿' }, opto.token)
    const d = expectOk(r, '保存草稿')
    return { detail: `draftId=${d.id} version=${d.version}` }
  })

  const drafts = expectOk(await call('GET', '/store/optometry/drafts/mine', undefined, opto.token), '我的草稿')
  const draft = (drafts || [])[0]

  await action('CON-06', '提交草稿', 'opto', '200', async () => {
    const r = await call('POST', `/store/optometry/drafts/${draft.id}/submit?version=${draft.version}`, undefined, opto.token)
    expectOk(r, '提交草稿')
    return { detail: `draft #${draft.id} → 已提交` }
  })

  await action('CON-07', '丢弃新草稿', 'opto', '200', async () => {
    const created = expectOk(await call('POST', '/store/optometry/drafts', { memberId: tempMember, storeId: store1, examDate: TODAY, odSph: -1.0, osSph: -1.0, remark: '待丢弃' }, opto.token), '建草稿')
    const r = await call('DELETE', `/store/optometry/drafts/${created.id}`, undefined, opto.token)
    expectOk(r, '丢弃草稿')
    return { detail: `draft #${created.id}` }
  })

  await action('CON-08', '待复核列表', 'manager', '200', async () => {
    const r = await call('GET', '/store/optometry/review/pending', undefined, manager.token)
    const d = expectOk(r, '待复核')
    return { detail: `${d.length} 条` }
  })

  await action('CON-09', '通过复核', 'manager', '200', async () => {
    const r = await call('POST', `/store/optometry/${exam.id}/review?pass=true&remark=${encodeURIComponent('按钮验收通过')}`, undefined, manager.token)
    expectOk(r, '复核')
    return { detail: `#${exam.id} → APPROVED` }
  })

  await action('CON-10', '会员历史处方', 'opto', '200', async () => {
    const r = await call('GET', `/store/optometry/member/${tempMember}`, undefined, opto.token)
    const d = expectOk(r, '历史处方')
    return { detail: `${d.length} 条` }
  })

  await action('CON-11', '处方详情', 'opto', '200', async () => {
    const r = await call('GET', `/store/optometry/${exam.id}`, undefined, opto.token)
    expectOk(r, '处方详情')
    return { detail: 'ok' }
  })

  // ---------- 商品（客户下单用） ----------
  const products = expectOk(await call('GET', '/trade/public/products', undefined, ''), '游客商品')
  const frame = products.find((p) => p.category === 'FRAME' && p.skus?.length)
  const lens = products.find((p) => p.category === 'LENS' && p.skus?.length)
  if (!frame || !lens) throw new Error('商品种子缺失')

  /** 脚本可重复执行：下单前确认门店有可用库存，不足则先走「入库」把库存补到 need */
  async function ensureStock(skuId, skuName, need = 3) {
    const inv = await call('GET', `/inventory/sku/${skuId}?storeId=${store1}`, undefined, manager.token)
    const available = inv.code === 0 && inv.data ? inv.data.qty - inv.data.locked : 0
    if (available >= need) return
    expectOk(
      await call('POST', '/inventory/inbound', { skuId, storeId: store1, qty: need, bizNo: `btn-${STAMP}-in-${skuId}`, skuName }, manager.token),
      '入库补库存'
    )
  }
  await ensureStock(frame.skus[0].skuId, frame.name, 2)
  await ensureStock(lens.skus[0].skuId, lens.name, 2)

  // ---------- 下单 / 支付 / 加工 / 取镜 ----------
  const order = expectOk(
    await call(
      'POST',
      '/trade/orders',
      {
        storeId: store1,
        memberId: tempMember,
        prescriptionId: exam.id,
        lensType: 'STOCK',
        pickupType: 'STORE',
        requestId: `btn-${STAMP}-order`,
        items: [
          { skuId: frame.skus[0].skuId, qty: 1 },
          { skuId: lens.skus[0].skuId, qty: 1 }
        ]
      },
      tempToken
    ),
    '顾客提交订单'
  )
  await action('CUS-04', '提交订单', 'customer', '200', async () => ({ detail: order.orderNo }))

  await action('CON-12', '订单列表/分页', 'sales', '200', async () => {
    const list = expectOk(await call('GET', '/trade/orders', undefined, sales.token), '订单列表')
    const page = expectOk(await call('GET', '/trade/orders/page?page=1&size=5', undefined, sales.token), '订单分页')
    return { detail: `list=${list.length} pageTotal=${page.total}` }
  })

  await action('CON-13', '订单详情 + 下一状态', 'sales', '200', async () => {
    const d = expectOk(await call('GET', `/trade/orders/${order.orderNo}`, undefined, sales.token), '订单详情')
    const next = expectOk(await call('GET', `/trade/orders/${order.orderNo}/next`, undefined, sales.token), '下一状态')
    return { detail: `status=${d.order.status} next=${next.join('/')}` }
  })

  await action('CON-14', '订单审核：店员无权限、审核岗放行', 'manager', '200', async () => {
    // 职责分离：下单店员不能审核；审核必须由 ORDER_AUDIT 岗位完成
    const denied = await call('POST', `/trade/orders/${order.orderNo}/audit?pass=true`, undefined, sales.token)
    if (!(denied.code === 403 || denied.http === 403)) {
      throw new Error(`店员审核未被拒绝：code=${denied.code} msg=${denied.msg}`)
    }
    expectOk(
      await call('POST', `/trade/orders/${order.orderNo}/audit?pass=true&remark=${encodeURIComponent('按钮验收：审核通过')}`, undefined, manager.token),
      '审核通过'
    )
    const d = expectOk(await call('GET', `/trade/orders/${order.orderNo}`, undefined, sales.token), '审核后详情')
    if (d.order.status !== 'PENDING_PAY') throw new Error(`审核后应为 PENDING_PAY，实际 ${d.order.status}`)
    return { detail: '店员 403 → 店长审核通过 → 待支付' }
  })

  // 驳回用例：新下一单，审核岗驳回 → 订单取消、审核记录落库
  const rejectOrder = expectOk(
    await call(
      'POST',
      '/trade/orders',
      {
        storeId: store1,
        memberId: tempMember,
        prescriptionId: exam.id,
        lensType: 'STOCK',
        pickupType: 'STORE',
        requestId: `btn-${STAMP}-order-reject`,
        items: [
          { skuId: frame.skus[0].skuId, qty: 1 },
          { skuId: lens.skus[0].skuId, qty: 1 }
        ]
      },
      tempToken
    ),
    '创建驳回测试订单'
  )

  await action('CON-14b', '订单审核驳回 → 取消并留痕', 'manager', '200', async () => {
    expectOk(
      await call('POST', `/trade/orders/${rejectOrder.orderNo}/audit?pass=false&remark=${encodeURIComponent('按钮验收：处方信息不完整')}`, undefined, manager.token),
      '审核驳回'
    )
    const d = expectOk(await call('GET', `/trade/orders/${rejectOrder.orderNo}`, undefined, tempToken), '驳回后详情')
    if (d.order.status !== 'CANCELLED') throw new Error(`驳回后应为 CANCELLED，实际 ${d.order.status}`)
    const audits = expectOk(await call('GET', `/trade/orders/${rejectOrder.orderNo}/audits`, undefined, tempToken), '审核记录')
    if (!audits.some((item) => item.action === 'REJECT')) throw new Error('审核驳回记录未落库')
    return { detail: 'CANCELLED + REJECT 记录' }
  })

  await action('CUS-05', '模拟支付', 'customer', '200', async () => {
    expectOk(await call('POST', `/trade/orders/${order.orderNo}/pay`, undefined, tempToken), '支付')
    const d = expectOk(await call('GET', `/trade/orders/${order.orderNo}`, undefined, tempToken), '支付后详情')
    return { detail: `status=${d.order.status} pickupCode=${d.order.pickupCode}` }
  })

  // 加工六工序（店铺端「推进下一道」）
  let labNo = null
  for (let i = 0; i < 8; i += 1) {
    const labs = expectOk(await call('GET', `/trade/lab/by-order/${order.orderNo}`, undefined, opto.token), '加工单')
    if (!labs.length) break
    labNo = labs[0].labNo
    const full = expectOk(await call('GET', `/trade/lab/${labNo}`, undefined, opto.token), '加工详情')
    if (!(full.nodes || []).some((n) => n.status === 'PENDING')) break
    await call('POST', `/trade/lab/${labNo}/advance`, undefined, opto.token)
  }
  await action('CON-15', '加工六工序推进', 'opto', '200', async () => {
    const d = expectOk(await call('GET', `/trade/orders/${order.orderNo}`, undefined, opto.token), '订单状态')
    return { detail: `labNo=${labNo} status=${d.order.status}` }
  })

  await action('CON-15b', '禁止绕过取镜码直接完成订单', 'sales', '业务拒绝', async () => {
    const r = await call('POST', `/trade/orders/${order.orderNo}/advance?target=FINISHED`, undefined, sales.token)
    if (r.code === 0) throw new Error('漏洞：允许用通用推进把订单置为已完成，绕过取镜码')
    return { detail: `已拒绝：${r.msg}` }
  })

  await action('CON-15c', '取镜码按角色裁剪', 'sales/opto', '200', async () => {
    const asSales = expectOk(await call('GET', `/trade/orders/${order.orderNo}`, undefined, sales.token), '店员看详情')
    const asOpto = expectOk(await call('GET', `/trade/orders/${order.orderNo}`, undefined, opto.token), '验光师看详情')
    if (!asSales.order.pickupCode) throw new Error('店员应能看到取镜码')
    if (asOpto.order.pickupCode) throw new Error('无核销权限的验光师不应拿到取镜码')
    return { detail: `店员可见 ${asSales.order.pickupCode}，验光师已裁剪` }
  })

  await action('CON-16', '加工单列表/详情', 'opto', '200', async () => {
    const list = expectOk(await call('GET', '/trade/lab/list', undefined, opto.token), '加工列表')
    if (!labNo) return { detail: '无加工单' }
    const detail = expectOk(await call('GET', `/trade/lab/${labNo}`, undefined, opto.token), '加工详情')
    return { detail: `list=${list.length} nodes=${detail.nodes.length}` }
  })

  await action('CON-17', '取镜核销', 'sales', '200', async () => {
    const d = expectOk(await call('GET', `/trade/orders/${order.orderNo}`, undefined, sales.token), '待取镜详情')
    if (d.order.status !== 'PENDING_PICKUP') throw new Error(`订单未到待取镜，实际 ${d.order.status}`)
    expectOk(await call('POST', `/trade/orders/${order.orderNo}/pickup?code=${d.order.pickupCode}`, undefined, sales.token), '核销')
    const after = expectOk(await call('GET', `/trade/orders/${order.orderNo}`, undefined, sales.token), '核销后')
    return { detail: `→ ${after.order.status}` }
  })

  await action('CON-18', '越权：店员不能看审计', 'sales', '403', async () => {
    const r = await call('GET', '/user/audit/list', undefined, sales.token)
    expectDenied(r, '审计越权')
    return { detail: '403' }
  })

  // ---------- 顾客侧：积分/券/消息/报告/智能体 ----------
  await action('CUS-06', '会员详情与积分流水', 'customer', '200', async () => {
    expectOk(await call('GET', `/user/member/${tempMember}`, undefined, tempToken), '会员详情')
    const p = expectOk(await call('GET', `/user/member/${tempMember}/points`, undefined, tempToken), '积分流水')
    return { detail: `points=${p.length} 条流水` }
  })

  await action('CUS-07', '优惠券：可领→领取→我的券', 'customer', '200', async () => {
    const avail = expectOk(await call('GET', `/trade/coupons/available?memberId=${tempMember}`, undefined, tempToken), '可领券')
    if (!avail.length) return { detail: '当前无可用券模板（跳过领取）' }
    const claim = await call('POST', `/trade/coupons/claim?memberId=${tempMember}&templateId=${avail[0].id}`, undefined, tempToken)
    expectOk(claim, '领券')
    const mine = expectOk(await call('GET', `/trade/coupons/my?memberId=${tempMember}`, undefined, tempToken), '我的券')
    return { detail: `可领=${avail.length} 我的=${mine.length}` }
  })

  await action('CUS-08', '消息中心：列表/已读', 'customer', '200', async () => {
    const list = expectOk(await call('GET', `/trade/notify/list?memberId=${tempMember}`, undefined, tempToken), '消息列表')
    expectOk(await call('POST', `/trade/notify/read?memberId=${tempMember}`, undefined, tempToken), '全部已读')
    if (list.length) {
      await call('POST', `/trade/notify/read-one?id=${list[0].id}&memberId=${tempMember}`, undefined, tempToken)
    }
    return { detail: `${list.length} 条` }
  })

  await action('CUS-09', '验光报告（本人最近一次）', 'customer', '200', async () => {
    const r = await call('GET', '/store/optometry/mine/latest', undefined, tempToken)
    expectOk(r, '最近处方')
    return { detail: r.data?.recordNo || '无' }
  })

  await action('CUS-10', '智能体对话（发送按钮）', 'customer', '200', async () => {
    const r = await call('POST', '/agent/chat', { sessionId: `btn-${STAMP}`, message: '帮我看看有哪些门店' }, customer.token)
    const d = expectOk(r, '智能体')
    return { detail: `steps=${d.steps?.length ?? 0} fallback=${d.fallback ?? '-'}` }
  })

  // ---------- 管理端：商品维护 ----------
  const spu = expectOk(
    await call('POST', '/trade/products', { name: `按钮验收镜架-${STAMP}`, brand: '验收', category: 'FRAME', material: '钛', frameWidthA: 50, frameBridgeDbl: 18, frameHeightB: 40, status: 1 }, admin.token),
    '新增商品'
  )
  await action('ADM-01', '新增商品（SPU）', 'admin', '200', async () => ({ detail: `spuId=${spu.id}` }))

  await action('ADM-02', '编辑商品', 'admin', '200', async () => {
    expectOk(await call('PUT', `/trade/products/${spu.id}`, { name: `按钮验收镜架-${STAMP}-改`, brand: '验收', category: 'FRAME', status: 1 }, admin.token), '编辑商品')
    return { detail: 'ok' }
  })

  // ProductSkuDTO 要求 body 里带 spuId，且必须与路径一致（后端 createSku 会校验）
  const sku = expectOk(
    await call('POST', `/trade/products/${spu.id}/skus`, { spuId: spu.id, skuCode: `BTN-${STAMP}`, spec: '50□18-145', price: 199, status: 1 }, admin.token),
    '新增规格'
  )
  await action('ADM-03', '新增规格（SKU）', 'admin', '200', async () => ({ detail: `skuId=${sku.id}` }))

  await action('ADM-04', '改价（编辑 SKU）', 'admin', '200', async () => {
    expectOk(
      await call('PUT', `/trade/products/skus/${sku.id}`, { spuId: spu.id, skuCode: `BTN-${STAMP}`, spec: '50□18-145', price: 209, status: 1 }, admin.token),
      '改价'
    )
    return { detail: '199→209' }
  })

  await action('ADM-05', '商品/规格上下架', 'admin', '200', async () => {
    expectOk(await call('POST', `/trade/products/skus/${sku.id}/status?value=0`, undefined, admin.token), '下架 SKU')
    expectOk(await call('POST', `/trade/products/${spu.id}/status?value=0`, undefined, admin.token), '下架 SPU')
    return { detail: 'SKU/SPU 已下架（验收数据）' }
  })

  await action('ADM-06', '商品图片上传', 'admin', '200', async () => {
    const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64')
    const form = new FormData()
    form.append('file', new Blob([png], { type: 'image/png' }), 'btn.png')
    const r = await call('POST', '/trade/products/image', form, admin.token, true)
    const url = expectOk(r, '图片上传')
    return { detail: url }
  })

  // ---------- 管理端：券模板 ----------
  // CouponTemplateDTO 要 validFrom/validTo 与 perMemberLimit（不是 validDays/perLimit）
  const tpl = expectOk(
    await call(
      'POST',
      '/trade/coupons/templates',
      {
        name: `按钮验收券-${STAMP}`,
        type: 'FIXED',
        thresholdAmount: 100,
        discountValue: 10,
        validFrom: `${dateAdd(-1)} 00:00:00`,
        validTo: `${dateAdd(30)} 23:59:59`,
        totalCount: 5,
        perMemberLimit: 1
      },
      admin.token
    ),
    '新建券模板'
  )
  await action('ADM-07', '新建/停用券模板', 'admin', '200', async () => {
    expectOk(await call('POST', `/trade/coupons/templates/${tpl.id}/status?value=0`, undefined, admin.token), '停用券模板')
    return { detail: `templateId=${tpl.id} 已停用` }
  })

  // ---------- 管理端：门店与验光师 ----------
  await action('ADM-08', '门店营业状态切换', 'admin', '200', async () => {
    expectOk(await call('POST', `/store/${store1}/status?value=0`, undefined, admin.token), '打烊')
    expectOk(await call('POST', `/store/${store1}/status?value=1`, undefined, admin.token), '恢复营业')
    return { detail: '打烊→恢复（已复原）' }
  })

  await action('ADM-09', '门店验光师列表', 'admin', '200', async () => {
    const r = await call('GET', `/store/${store1}/optometrists`, undefined, admin.token)
    const d = expectOk(r, '验光师列表')
    return { detail: `${d.length} 人，手机号=${d[0]?.phone || '-'}` }
  })

  // ---------- 管理端：会员 ----------
  await action('ADM-10', '会员搜索 + 积分调整（+10/−10）', 'admin', '200', async () => {
    const list = expectOk(await call('GET', `/user/member/list?keyword=${TEMP_PHONE}`, undefined, admin.token), '会员搜索')
    expectOk(await call('POST', `/user/member/${tempMember}/points/adjust?change=10&reason=${encodeURIComponent('按钮验收')}`, undefined, admin.token), '加积分')
    expectOk(await call('POST', `/user/member/${tempMember}/points/adjust?change=-10&reason=${encodeURIComponent('按钮验收回滚')}`, undefined, admin.token), '扣积分')
    return { detail: `搜索命中=${list.length}，积分已复原` }
  })

  // ---------- 管理端：账号与授权 ----------
  await action('ADM-11', '账号列表', 'admin', '200', async () => {
    const r = await call('GET', '/user/admin/users', undefined, admin.token)
    const d = expectOk(r, '账号列表')
    return { detail: `${d.length} 个账号` }
  })

  await action('ADM-12', '临时授权 + 撤销', 'admin', '200', async () => {
    // 后端 LocalDateTime 默认格式是 "yyyy-MM-dd HH:mm:ss"（空格分隔），不是 ISO 'T'
    const expireAt = `${dateAdd(2)} 18:00:00`
    const grant = await call('POST', `/user/admin/users/${sales.userId}/roles/grant`, { roleCode: 'LAB', expireAt, reason: '按钮验收临时授权' }, admin.token)
    if (grant.code !== 0) throw new Error(`授权失败: ${grant.msg}`)
    expectOk(await call('POST', `/user/admin/users/${sales.userId}/roles/revoke?roleCode=LAB`, undefined, admin.token), '撤销授权')
    return { detail: 'LAB 授权→撤销' }
  })

  await action('ADM-13', '账号启停（启用幂等）', 'admin', '200', async () => {
    expectOk(await call('POST', `/user/admin/users/${sales.userId}/status?enabled=true`, undefined, admin.token), '启用账号')
    return { detail: '已启用（无副作用）' }
  })

  await action('ADM-14', '强制下线（店员重新登录）', 'admin', '200', async () => {
    expectOk(await call('POST', `/user/admin/users/${sales.userId}/force-logout`, undefined, admin.token), '强制下线')
    const again = await call('GET', '/trade/orders', undefined, sales.token)
    if (!(again.http === 401 || again.code === 401 || again.code === 403)) {
      throw new Error(`旧令牌未失效：http=${again.http} code=${again.code}`)
    }
    // login() 已经返回 data，这里不能再套 expectOk
    await login('sales01')
    return { detail: '旧令牌失效，重新登录成功' }
  })

  // ---------- 管理端：审计/报表/字段策略 ----------
  await action('ADM-15', '审计日志查询', 'admin', '200', async () => {
    const r = await call('GET', '/user/audit/list?limit=20', undefined, admin.token)
    const d = expectOk(r, '审计')
    return { detail: `${d.length} 条` }
  })

  await action('ADM-16', '营收报表 + 门店对比', 'admin', '200', async () => {
    const s = expectOk(await call('GET', `/trade/report/summary?dateFrom=${dateAdd(-30)}&dateTo=${TODAY}`, undefined, admin.token), '报表')
    const c = expectOk(await call('GET', '/trade/report/store-compare', undefined, admin.token), '门店对比')
    return { detail: `total=${s.total} stores=${c.length}` }
  })

  await action('ADM-17', '字段策略读取与保存（原值回写）', 'admin', '200', async () => {
    const list = expectOk(await call('GET', '/store/optometry/policies', undefined, admin.token), '策略列表')
    if (!list.length) return { detail: '暂无策略' }
    // FieldPolicyUpdateDTO = { roleCode, accessLevel, reason }
    const p = list[0]
    expectOk(
      await call('POST', '/store/optometry/policies', { roleCode: p.roleCode, accessLevel: p.accessLevel, reason: '按钮验收：原值回写' }, admin.token),
      '保存策略'
    )
    const history = expectOk(await call('GET', '/store/optometry/policies/history', undefined, admin.token), '策略历史')
    return { detail: `${list.length} 条策略，历史 ${history.length} 条` }
  })

  // ---------- 汇总 ----------
  const failed = results.filter((r) => !r.ok)
  const report = {
    time: new Date().toISOString(),
    base: BASE,
    tempMember,
    total: results.length,
    passed: results.length - failed.length,
    failed: failed.length,
    results
  }
  const out = path.join(__dirname, '..', '..', 'evidence', 'button-actions-result.json')
  fs.mkdirSync(path.dirname(out), { recursive: true })
  fs.writeFileSync(out, JSON.stringify(report, null, 2), 'utf8')
  console.log(`\n${report.passed}/${report.total} 通过，结果写入 ${out}`)
  if (failed.length) process.exitCode = 1
}

main().catch((e) => {
  console.error('\n脚本中断：', e.message)
  process.exitCode = 1
})
