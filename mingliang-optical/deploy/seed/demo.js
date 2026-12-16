/**
 * 演示数据重建脚本（可重复执行）
 *
 * 目的：让「预约 → 验光建档 → 处方复核 → 下单 → 支付 → 加工六工序 → 待取镜/已取镜」
 * 这条主链路在任意一台机器上都能一键复现，不再依赖联调残留数据。
 *
 * 用法：
 *   1) 先启动 6 个后端服务（start-local.ps1）
 *   2) node deploy/seed/demo.js
 *   可选环境变量：
 *     API_BASE      默认 http://127.0.0.1:8080/api
 *     DEMO_DATE     演示基准日期，默认今天（yyyy-MM-dd）
 *
 * 幂等策略：
 *   - 号源批量生成：后端按 (验光师, 日期, 开始时间) 去重，重复执行只补缺
 *   - 预约/订单：使用固定 requestId（含目标日期），重复执行会返回原记录
 *   - 验光单：当天已有该会员的验光单则跳过，避免重复建档
 *   - 支付/推进/核销：对「已处理」类错误容错，不中断脚本
 *
 * 退出码：0 全部通过；1 有断言失败。
 */

const fs = require('fs')
const path = require('path')

const BASE = process.env.API_BASE || 'http://127.0.0.1:8080/api'

/** 本地日期格式化。不能用 toISOString：东八区 00:00 会被 UTC 换算成前一天。 */
function localDate(d) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

const TODAY = process.env.DEMO_DATE || localDate(new Date())

const report = { time: new Date().toISOString(), base: BASE, date: TODAY, steps: [], failures: [] }

let currentToken = ''

function log(msg) {
  console.log(`  ${msg}`)
}

function step(name, detail) {
  report.steps.push({ name, ok: true, detail })
  console.log(`[OK] ${name}${detail ? ` — ${detail}` : ''}`)
}

function fail(name, err) {
  const msg = err?.message || String(err)
  report.failures.push({ name, message: msg })
  console.error(`[FAIL] ${name} — ${msg}`)
}

async function req(method, reqPath, body, token = currentToken) {
  const res = await fetch(BASE + reqPath, {
    method,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      ...(token ? { Authorization: `Bearer ${token}` } : {})
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  let payload = null
  try {
    payload = await res.json()
  } catch {
    throw new Error(`${method} ${reqPath} 返回非 JSON（HTTP ${res.status}）`)
  }
  if (!res.ok || (payload && payload.code !== 0)) {
    const err = new Error(payload?.msg || `HTTP ${res.status}`)
    err.code = payload?.code ?? res.status
    throw err
  }
  return payload.data
}

/** 对「已存在/已处理/状态不允许」这类可容忍错误返回 null，其余继续抛 */
async function tryReq(method, reqPath, body, token) {
  try {
    return await req(method, reqPath, body, token)
  } catch (e) {
    if (/已|重复|存在|不允许|状态|不能/.test(e.message)) return null
    throw e
  }
}

async function login(username, password = '123456') {
  return req('POST', '/user/login', { username, password }, '')
}

function dateAdd(days) {
  const d = new Date(`${TODAY}T00:00:00`)
  d.setDate(d.getDate() + days)
  return localDate(d)
}

function assert(cond, name, detail) {
  if (cond) {
    step(name, detail)
  } else {
    fail(name, new Error(detail || '断言失败'))
  }
  return cond
}

async function main() {
  console.log(`\n=== 演示数据重建 ${TODAY} @ ${BASE} ===\n`)

  // ---------- 0. 登录 ----------
  const manager1 = await login('manager01')
  const manager2 = await login('manager02')
  const opto1 = await login('opto01')
  const sales1 = await login('sales01')
  const c1 = await login('customer01')
  const c2 = await login('customer02')
  await login('admin')
  step('登录演示账号', 'admin / manager01 / manager02 / opto01 / sales01 / customer01 / customer02')

  const store1 = manager1.storeId || 1
  const store2 = manager2.storeId || 2
  const memberC1 = c1.memberId
  const memberC2 = c2.memberId
  if (!memberC1 || !memberC2) throw new Error('顾客账号未绑定会员档案，请检查 01_user.sql 种子')
  step('解析会员与门店', `customer01=${memberC1}, customer02=${memberC2}, store1=${store1}, store2=${store2}`)

  // ---------- 1. 号源 ----------
  const optos1 = await req('GET', `/store/${store1}/optometrists`, undefined, manager1.token)
  const optos2 = await req('GET', `/store/${store2}/optometrists`, undefined, manager2.token)
  const optoMain = optos1[0]
  if (!optoMain) throw new Error('1 号店没有验光师，无法生成号源')
  step('读取验光师', `1 号店 ${optos1.length} 人，2 号店 ${optos2.length} 人`)

  const templates = [
    { startTime: '09:00', endTime: '09:30', capacity: 2 },
    { startTime: '09:30', endTime: '10:00', capacity: 2 },
    { startTime: '10:00', endTime: '10:30', capacity: 2 },
    { startTime: '10:30', endTime: '11:00', capacity: 2 },
    { startTime: '14:00', endTime: '14:30', capacity: 2 },
    { startTime: '14:30', endTime: '15:00', capacity: 2 },
    { startTime: '15:00', endTime: '15:30', capacity: 2 }
  ]

  for (const [token, storeId, optos] of [
    [manager1.token, store1, optos1],
    [manager2.token, store2, optos2]
  ]) {
    for (const opto of optos.slice(0, 2)) {
      const r = await tryReq(
        'POST',
        '/store/slots/batch',
        { storeId, optometristId: opto.id, dateFrom: dateAdd(1), dateTo: dateAdd(7), templates },
        token
      )
      if (r) log(`门店 ${storeId} 验光师 ${opto.name}：新增号源 created=${r.created ?? '?'} skipped=${r.skipped ?? '?'}`)
    }
  }
  step('批量生成未来 7 天号源', `门店 ${store1}/${store2}，每店前 2 位验光师`)

  // ---------- 2. 预约 ----------
  // 游客号源接口返回三态对象：{ id, startTime, endTime, state: 'AVAILABLE' | 'FULL' | 'CLOSED' }
  const visitDate = dateAdd(1)
  const pubSlots = await req(
    'GET',
    `/store/public/slots?optometristId=${optoMain.id}&date=${visitDate}`,
    undefined,
    ''
  )
  const availableSlots = (Array.isArray(pubSlots) ? pubSlots : []).filter((s) => s.state === 'AVAILABLE')

  let appointment = null
  if (availableSlots[0]) {
    appointment = await tryReq(
      'POST',
      '/store/appointments',
      {
        memberId: memberC1,
        storeId: store1,
        optometristId: optoMain.id,
        slotId: availableSlots[0].id,
        requestId: `demo-${TODAY}-appt-c1-${visitDate}`
      },
      c1.token
    )
    step(
      '顾客在线预约',
      appointment ? `${appointment.appointmentNo} ${appointment.appointDate} ${appointment.startTime}` : '已存在，跳过'
    )
  } else {
    fail('顾客在线预约', new Error(`${visitDate} 没有可用号源`))
  }

  // 第二个预约：到店核销演示
  if (availableSlots[1] && appointment) {
    const appt2 = await tryReq(
      'POST',
      '/store/appointments',
      {
        memberId: memberC2,
        storeId: store1,
        optometristId: optoMain.id,
        slotId: availableSlots[1].id,
        requestId: `demo-${TODAY}-appt-c2-${visitDate}`
      },
      c2.token
    )
    if (appt2 && appt2.status === 'BOOKED') {
      await tryReq('POST', `/store/appointments/${appt2.id}/checkin`, undefined, sales1.token)
      step('到店核销演示', `${appt2.appointmentNo} -> ARRIVED`)
    } else {
      step('到店核销演示', '预约已存在或已核销，跳过')
    }
  }

  // ---------- 3. 验光建档 ----------
  async function ensureExam(memberId, payload, label) {
    const existing = await req('GET', `/store/optometry/member/${memberId}`, undefined, opto1.token)
    const todayRecord = (existing || []).find((r) => r.examDate === TODAY)
    if (todayRecord) {
      step(`${label}验光建档`, `已存在 ${todayRecord.recordNo}，复用`)
      return todayRecord
    }
    const created = await req(
      'POST',
      '/store/optometry',
      {
        memberId,
        storeId: store1,
        optometristId: optoMain.id,
        examDate: TODAY,
        odSph: -2.5,
        odCyl: -0.75,
        odAxis: 175,
        odVa: '1.0',
        osSph: -2.25,
        osCyl: -0.5,
        osAxis: 5,
        osVa: '1.0',
        pd: 64,
        pdOd: 32.5,
        pdOs: 31.5,
        phOd: 24,
        phOs: 24,
        iopOd: 16,
        iopOs: 15,
        examType: 'PHOROPTER',
        remark: '演示数据：常规近视处方',
        ...payload
      },
      opto1.token
    )
    step(`${label}验光建档`, `${created.recordNo} 风险=${created.riskLevel} 复核=${created.reviewStatus}`)
    return created
  }

  // 常规处方：无需复核
  const examNormalC1 = await ensureExam(memberC1, {}, 'customer01 常规')

  // 高风险处方：customer02 高度近视（SE <= -6.00）→ 进复核队列
  const examHighC2 = await ensureExam(
    memberC2,
    {
      odSph: -7.0,
      odCyl: -1.0,
      odAxis: 180,
      osSph: -6.5,
      osCyl: -1.5,
      osAxis: 170,
      examType: 'SUBJECTIVE',
      remark: '演示数据：高度近视，应进高风险复核'
    },
    'customer02 高风险'
  )
  assert(
    examHighC2.riskLevel === 'HIGH',
    '高风险处方进入复核队列',
    `riskLevel=${examHighC2.riskLevel} reason=${examHighC2.riskReason || ''}`
  )

  // ---------- 4. 处方复核 ----------
  if (examHighC2.reviewStatus === 'PENDING') {
    await req(
      'POST',
      `/store/optometry/${examHighC2.id}/review?pass=true&remark=${encodeURIComponent('演示复核通过')}`,
      undefined,
      manager1.token
    )
    step('店长复核高风险处方', `#${examHighC2.id} -> APPROVED`)
  } else {
    step('店长复核高风险处方', `当前状态 ${examHighC2.reviewStatus}，跳过`)
  }

  // ---------- 5. 下单 ----------
  // 游客商品接口是扁平结构：{ spuId, name, category, skus:[{ skuId, spec, price, stockState }] }
  const products = await req('GET', '/trade/public/products', undefined, '')
  const frames = (products || []).filter((p) => p.category === 'FRAME' && p.skus?.length)
  const lenses = (products || []).filter((p) => p.category === 'LENS' && p.skus?.length)
  if (!frames.length || !lenses.length) throw new Error('商品种子缺失：需要至少一个 FRAME 与一个 LENS SPU')
  const skuFrame = { id: frames[0].skus[0].skuId, spec: frames[0].skus[0].spec, name: frames[0].name }
  const skuLens = { id: lenses[0].skus[0].skuId, spec: lenses[0].skus[0].spec, name: lenses[0].name }
  step('读取商品', `镜架 ${skuFrame.name}/${skuFrame.spec}，镜片 ${skuLens.name}/${skuLens.spec}`)

  async function ensureOrder(token, memberId, prescriptionId, requestId, lensType) {
    const created = await tryReq(
      'POST',
      '/trade/orders',
      {
        storeId: store1,
        memberId,
        prescriptionId,
        lensType: lensType || 'STOCK',
        pickupType: 'STORE',
        requestId,
        items: [
          { skuId: skuFrame.id, qty: 1 },
          { skuId: skuLens.id, qty: 1 }
        ]
      },
      token
    )
    if (!created) {
      const list = await req('GET', '/trade/orders', undefined, token)
      return (list || [])[0] || null
    }
    return created
  }

  const orderA = await ensureOrder(c1.token, memberC1, examNormalC1.id, `demo-${TODAY}-order-A`)
  if (orderA) step('创建订单 A（待取镜演示）', orderA.orderNo)
  const orderB = await ensureOrder(c2.token, memberC2, examHighC2.id, `demo-${TODAY}-order-B`)
  if (orderB) step('创建订单 B（已取镜演示）', orderB.orderNo)
  const orderC = await ensureOrder(c1.token, memberC1, examNormalC1.id, `demo-${TODAY}-order-C`)
  if (orderC) step('创建订单 C（待支付演示）', orderC.orderNo)

  // ---------- 6. 支付 + 加工 ----------
  // 角色分工：订单推进用店员（SALES），支付用下单人本人，加工工序用验光师（兼 LAB 岗）。
  async function driveToPickup(order, ownerToken, label) {
    if (!order) return null
    let detail = await req('GET', `/trade/orders/${order.orderNo}`, undefined, ownerToken)

    // 新建订单落在 PENDING_AUDIT，需由独立审核岗（店长兼任）审核通过后才能支付
    if (detail.order.status === 'PENDING_AUDIT') {
      await req(
        'POST',
        `/trade/orders/${order.orderNo}/audit?pass=true&remark=${encodeURIComponent('演示数据：审核通过')}`,
        undefined,
        manager1.token
      )
      detail = await req('GET', `/trade/orders/${order.orderNo}`, undefined, ownerToken)
    }

    if (detail.order.status === 'PENDING_PAY') {
      await req('POST', `/trade/orders/${order.orderNo}/pay`, undefined, ownerToken)
    }

    // 加工六工序：opto01 同时挂 LAB 岗位
    for (let i = 0; i < 8; i += 1) {
      const labs = await req('GET', `/trade/lab/by-order/${order.orderNo}`, undefined, opto1.token)
      const lab = (labs || [])[0]
      if (!lab) break
      const full = await req('GET', `/trade/lab/${lab.labNo}`, undefined, opto1.token)
      const pending = (full.nodes || []).find((n) => n.status === 'PENDING')
      if (!pending) break
      await tryReq('POST', `/trade/lab/${lab.labNo}/advance`, undefined, opto1.token)
    }

    const after = await req('GET', `/trade/orders/${order.orderNo}`, undefined, ownerToken)
    step(`${label}支付并推进加工`, `${after.order.status} 取镜码=${after.order.pickupCode || '无'}`)
    return after
  }

  const pickupA = await driveToPickup(orderA, c1.token, '订单 A ')
  assert(pickupA?.order?.status === 'PENDING_PICKUP', '订单 A 到达待取镜', `实际 ${pickupA?.order?.status}`)

  const pickupB = await driveToPickup(orderB, c2.token, '订单 B ')
  if (pickupB?.order?.pickupCode) {
    await tryReq(
      'POST',
      `/trade/orders/${orderB.orderNo}/pickup?code=${pickupB.order.pickupCode}`,
      undefined,
      sales1.token
    )
    const finished = await req('GET', `/trade/orders/${orderB.orderNo}`, undefined, c2.token)
    step('订单 B 取镜核销', `${finished.order.status} pickupTime=${finished.order.pickupTime || '—'}`)
  }

  // 订单 C：审核岗通过后停在待支付，顾客端才有"去支付"按钮
  if (orderC) {
    let c = await req('GET', `/trade/orders/${orderC.orderNo}`, undefined, c1.token)
    if (c.order.status === 'PENDING_AUDIT') {
      await req(
        'POST',
        `/trade/orders/${orderC.orderNo}/audit?pass=true&remark=${encodeURIComponent('演示数据：审核通过，等待顾客支付')}`,
        undefined,
        manager1.token
      )
      c = await req('GET', `/trade/orders/${orderC.orderNo}`, undefined, c1.token)
    }
    step('订单 C 状态', `${c.order.status}（演示顾客端"去支付"按钮）`)
  }

  // ---------- 7. 库存与报表抽查 ----------
  const inv = await req('GET', `/inventory/sku/${skuFrame.id}?storeId=${store1}`, undefined, manager1.token)
  step('库存抽查', `SKU ${skuFrame.spec} qty=${inv.qty} locked=${inv.locked} available=${inv.qty - inv.locked}`)

  const summary = await req('GET', '/trade/report/summary', undefined, manager1.token)
  const totalRevenue =
    summary?.totalAmount ?? summary?.totalRevenue ?? summary?.summary?.totalAmount ?? '(见接口返回)'
  step('营收报表抽查', `指标字段=${Object.keys(summary || {}).slice(0, 6).join(',')} 营收=${totalRevenue}`)

  // ---------- 8. 汇总 ----------
  report.demo = {
    storeId: store1,
    memberIds: [memberC1, memberC2],
    normalExamId: examNormalC1.id,
    highRiskExamId: examHighC2.id,
    orders: {
      pendingPickup: orderA?.orderNo,
      finished: orderB?.orderNo,
      pendingPay: orderC?.orderNo
    },
    pickupCode: pickupA?.order?.pickupCode
  }

  console.log('\n=== 汇总 ===')
  console.log(JSON.stringify(report.demo, null, 2))
  if (report.failures.length) {
    console.error(`\n有 ${report.failures.length} 个断言失败`)
    process.exitCode = 1
  } else {
    console.log('\n全部步骤通过')
  }
  return report
}

main()
  .then((r) => {
    const out = path.join(__dirname, '..', '..', 'evidence', 'demo-seed-result.json')
    fs.mkdirSync(path.dirname(out), { recursive: true })
    fs.writeFileSync(out, JSON.stringify(r, null, 2), 'utf8')
    console.log(`结果已写入 ${out}`)
  })
  .catch((e) => {
    console.error('\n脚本中断：', e.message)
    process.exitCode = 1
  })
