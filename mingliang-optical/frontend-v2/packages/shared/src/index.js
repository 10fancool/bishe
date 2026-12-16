/**
 * 三端共用的常量与格式化。
 *
 * 原则：角色只以中文出现。任何模板都不得直接渲染 role code，
 * 一律走 roleName()。旧版 403 页面直接 join 角色码，显示成
 * "SYS_ADMIN / HQ_OPS" 就是这么来的。
 */

export const ROLE_NAMES = {
  CONSUMER: '顾客',
  SALES: '店员',
  OPTOMETRY: '验光师',
  LAB: '加工技师',
  QC: '质检员',
  STORE_MGR: '店长',
  ORDER_AUDIT: '订单审核',
  HQ_OPS: '总部运营',
  SYS_ADMIN: '系统管理员'
}

/** 管理端两个视角：一个端，两个命名空间 */
export const ADMIN_VIEWS = {
  OPS: { key: 'OPS', label: '运营视角', role: 'HQ_OPS', roleLabel: '总部运营' },
  PLATFORM: { key: 'PLATFORM', label: '平台视角', role: 'SYS_ADMIN', roleLabel: '系统管理员' }
}

export function roleName(code) {
  if (!code) return '—'
  return ROLE_NAMES[code] || code
}

export function roleNames(list) {
  if (!Array.isArray(list) || list.length === 0) return '—'
  return list.map(roleName).join(' / ')
}

/**
 * 三端入口地址：按当前访问主机动态拼接。
 * 旧版写死 http://localhost:518x，演示机换 IP/端口后「前往门店工作台」等跳转会失效。
 *
 * 公网演示时三端挂在同一个域名的不同路径下（/customer/ /console/ /admin/），
 * 这时切换端只能走路径，不能再拼 :端口。
 */
const SHARE_PREFIX = { 5181: '/customer', 5182: '/console', 5183: '/admin' }

export function appUrl(port) {
  const base = (typeof import.meta !== 'undefined' && import.meta.env && import.meta.env.BASE_URL) || '/'
  if (base !== '/' && SHARE_PREFIX[Number(port)]) {
    return SHARE_PREFIX[Number(port)]
  }
  const protocol = typeof location !== 'undefined' && location.protocol ? location.protocol : 'http:'
  const host = typeof location !== 'undefined' && location.hostname ? location.hostname : 'localhost'
  return `${protocol}//${host}:${port}`
}

/** 金额：分转元，保留两位；后端本身就是元，这里只负责格式 */
export function money(value) {
  const n = Number(value)
  if (!Number.isFinite(n)) return '¥0.00'
  return `¥${n.toFixed(2)}`
}

export function dateText(value) {
  if (!value) return '—'
  return String(value).slice(0, 10)
}

export function dateTimeText(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

/** 库存三态：游客态只给这三档，不给数字 */
export const STOCK_STATES = {
  IN_STOCK: { label: '有货', tone: 'success' },
  LOW: { label: '库存紧张', tone: 'warning' },
  OUT: { label: '暂时缺货', tone: 'danger' },
  UNKNOWN: { label: '到店确认', tone: 'muted' }
}

export function stockState(code) {
  return STOCK_STATES[code] || STOCK_STATES.UNKNOWN
}

/**
 * 订单明细的规格副标题。
 * 明细名现在存「商品名 + 规格」，规格已包含在名称里时不再重复显示。
 */
export function itemSpecLabel(name, spec) {
  if (!spec) return '—'
  const text = String(name || '').trim()
  return text.endsWith(String(spec).trim()) ? '' : spec
}

/** 订单状态中文 */
export const ORDER_STATUS = {
  PENDING_AUDIT: '待确认',
  PENDING_PAY: '待支付',
  PENDING_LAB: '待加工',
  LAB: '加工中',
  PENDING_QC: '质检/包装',
  PENDING_PICKUP: '待取镜',
  FINISHED: '已完成',
  REFUND_REQUESTED: '退款审核中',
  REFUNDED: '已退款',
  CANCELLED: '已取消'
}

export function orderStatus(code) {
  return ORDER_STATUS[code] || code || '—'
}

/** 折射率档位说明，用于顾客端解释「1.67 是什么」 */
export const LENS_INDEX_HINT = {
  '1.56': '常规折射率，适合中低度数',
  '1.60': '较薄，中度近视的常见选择',
  '1.67': '更薄，中高度数推荐',
  '1.74': '最薄，高度数用'
}

/* ============================================================
 * 以下为店铺端 / 管理端共用的业务字典。
 * 原则：后端返回英文枚举，前端只渲染中文；不认识的码原样显示，
 * 避免后端新增状态时前端变空白。
 * ============================================================ */

/** 预约状态 */
export const APPOINTMENT_STATUS = {
  BOOKED: '已预约',
  ARRIVED: '已到店',
  CANCELLED: '已取消',
  FINISHED: '已完成',
  NO_SHOW: '已爽约'
}

export function appointmentStatus(code) {
  return APPOINTMENT_STATUS[code] || code || '—'
}

/** 处方复核状态 */
export const REVIEW_STATUS = {
  NOT_REQUIRED: '无需复核',
  PENDING: '待复核',
  APPROVED: '复核通过',
  REJECTED: '复核驳回'
}

export function reviewStatus(code) {
  return REVIEW_STATUS[code] || code || '—'
}

/** 处方风险等级：只含患者风险，不含老视/渐进（那是验配提示） */
export const RISK_LEVEL = {
  NORMAL: { label: '常规', tone: 'success' },
  HIGH: { label: '高风险', tone: 'danger' }
}

export function riskLevel(code) {
  return RISK_LEVEL[code] || { label: code || '—', tone: 'muted' }
}

/** 验光单流转状态 */
export const FORM_STATUS = {
  DRAFT: '草稿',
  SUBMITTED: '已提交'
}

export function formStatus(code) {
  return FORM_STATUS[code] || code || '—'
}

/** 加工六工序（与后端 LabService 的 nodeCode 一一对应） */
export const LAB_NODES = [
  { code: 'PICK_LENS', label: '选片' },
  { code: 'EDGE', label: '磨边' },
  { code: 'ASSEMBLE', label: '装配' },
  { code: 'QC', label: '质检' },
  { code: 'PACK', label: '包装' },
  { code: 'ARRIVE', label: '到店' }
]

export function labNodeName(code) {
  return LAB_NODES.find((n) => n.code === code)?.label || code || '—'
}

/** 验光方式 */
export const EXAM_TYPES = [
  { value: 'COMPUTER', label: '电脑验光' },
  { value: 'SUBJECTIVE', label: '主觉插片' },
  { value: 'PHOROPTER', label: '综合验光仪' },
  { value: 'OTHER', label: '其他' }
]

export function examTypeLabel(code) {
  return EXAM_TYPES.find((e) => e.value === code)?.label || code || '—'
}

/** 镜片类型 */
export const LENS_TYPES = [
  { value: 'STOCK', label: '库存片（1~3 天）' },
  { value: 'CUSTOM', label: '定制片（5~7 天）' }
]

export function lensTypeLabel(code) {
  return LENS_TYPES.find((e) => e.value === code)?.label || code || '—'
}

/** 取镜方式 */
export const PICKUP_TYPES = [
  { value: 'STORE', label: '到店自取' },
  { value: 'EXPRESS', label: '快递配送' }
]

export function pickupTypeLabel(code) {
  return PICKUP_TYPES.find((e) => e.value === code)?.label || code || '—'
}

/** 订单状态对应的色调，用于标签 */
export const ORDER_STATUS_TONE = {
  PENDING_AUDIT: 'muted',
  PENDING_PAY: 'warning',
  PENDING_LAB: 'info',
  LAB: 'info',
  PENDING_QC: 'warning',
  PENDING_PICKUP: 'success',
  FINISHED: 'success',
  REFUND_REQUESTED: 'warning',
  REFUNDED: 'danger',
  CANCELLED: 'muted'
}

export function orderStatusTone(code) {
  return ORDER_STATUS_TONE[code] || 'muted'
}

/** 退款/退货申请状态 */
export const REFUND_STATUS = {
  PENDING: '待审核',
  APPROVED: '已通过',
  REJECTED: '已驳回',
  CANCELLED: '已撤销'
}

export function refundStatus(code) {
  return REFUND_STATUS[code] || code || '—'
}

/** 退款/退货类型 */
export const REFUND_TYPE = {
  REFUND: '退款',
  RETURN: '退货/售后'
}

export function refundType(code) {
  return REFUND_TYPE[code] || code || '—'
}

/** 可申请退款的订单状态（已支付未取镜）；已完成只能申请退货 */
export const REFUND_REQUEST_STATUSES = ['PENDING_LAB', 'LAB', 'PENDING_QC', 'PENDING_PICKUP']

/** 订单审核动作 */
export const ORDER_AUDIT_ACTION = {
  PASS: '审核通过',
  REJECT: '审核驳回'
}

export function auditActionLabel(code) {
  return ORDER_AUDIT_ACTION[code] || code || '—'
}

/** 优惠券状态与类型 */
export const COUPON_STATUS = {
  UNUSED: '未使用',
  USED: '已使用',
  EXPIRED: '已过期'
}

export function couponStatus(code) {
  return COUPON_STATUS[code] || code || '—'
}

export const COUPON_TYPE = {
  FIXED: '满减券',
  PERCENT: '折扣券'
}

export function couponType(code) {
  return COUPON_TYPE[code] || code || '—'
}

/** 门店营业状态 */
export const STORE_STATUS = {
  1: '营业中',
  0: '已打烊'
}

export function storeStatus(code) {
  return STORE_STATUS[code] ?? String(code ?? '—')
}

/** 屈光度显示：正数补 +，避免「4.00」分不清正负 */
export function diopter(value) {
  if (value === null || value === undefined || value === '') return '—'
  const n = Number(value)
  if (!Number.isFinite(n)) return '—'
  return `${n > 0 ? '+' : ''}${n.toFixed(2)}`
}

/** 轴位：整数 + ° */
export function axisText(value) {
  if (value === null || value === undefined || value === '') return '—'
  return `${value}°`
}

/** 等效球镜 SE = SPH + CYL/2，保留两位 */
export function equivalentSphere(sph, cyl) {
  const s = Number(sph)
  const c = Number(cyl)
  if (!Number.isFinite(s)) return null
  return s + (Number.isFinite(c) ? c / 2 : 0)
}

/** 百分比显示（券 0.8 → 8 折） */
export function percentText(value) {
  const n = Number(value)
  if (!Number.isFinite(n)) return '—'
  return `${(n * 10).toFixed(1).replace(/\.0$/, '')} 折`
}

// 后端 LocalDate/LocalDateTime 使用上海时区，不依赖浏览器所在时区。
export function shanghaiTime(now = Date.now()) {
  return new Date(now + 8 * 3600000).toISOString()
}

export function todayText(offsetDays = 0, now = Date.now()) {
  return shanghaiTime(now + offsetDays * 86400000).slice(0, 10)
}

export function validDay(day) {
  return typeof day === 'string' && /^\d{4}-\d\d-\d\d$/.test(day) &&
    Number.isFinite(Date.parse(day)) && new Date(day).toISOString().startsWith(day)
}

export function bookingDay(day, now = Date.now()) {
  const today = todayText(0, now)
  return validDay(day) && day >= today ? day : today
}

// Element Plus 传入的是日期面板上的本地日历格。
export function pastCalendarDay(day) {
  const key = [day.getFullYear(), day.getMonth() + 1, day.getDate()].map(n => String(n).padStart(2, '0')).join('-')
  return key < todayText()
}

export function slotStarted(date, time, now = Date.now()) {
  return !time || date + 'T' + time.slice(0, 5) <= shanghaiTime(now).slice(0, 16)
}

export function rxBlockReason(record, today = todayText()) {
  if (!record) return '请选择有效处方'
  if (record.superseded) return '已有更正版本，请选择新处方'
  if (record.formStatus === 'DRAFT') return '未提交的草稿不可用'
  if (record.reviewStatus === 'PENDING') return '复核中，暂不可下单'
  if (record.reviewStatus === 'REJECTED') return '复核驳回，请重新验光'
  if (record.reviewStatus != null && !['APPROVED', 'NOT_REQUIRED'].includes(record.reviewStatus)) return '处方状态不可用'
  const until = record.validUntil?.slice(0, 10)
  if (until && !validDay(until)) return '有效期异常，请联系门店核对'
  return until && until < today ? '已过期（有效期至 ' + until + '）' : ''
}

export function shanghaiTimestamp(value) {
  const deadline = value?.replace(' ', 'T')
  if (!deadline) return NaN
  return Date.parse(/(Z|[+-]\d\d:\d\d)$/.test(deadline) ? deadline : deadline + '+08:00')
}

export function paymentSeconds(order, now = Date.now()) {
  const time = shanghaiTimestamp(order?.payDeadline)
  return Number.isFinite(time) ? Math.max(0, Math.ceil((time - now) / 1000)) : null
}

export function orderHint(order, now = Date.now()) {
  if (order?.pendingAction === 'PAY') return '支付已受理，正在确认库存，请勿重复支付'
  if (order?.pendingAction === 'REFUND') return '售后已通过，正在办理退款'
  if (order?.status === 'REFUNDED') return '退款已完成，积分可能稍后到账'
  if (order?.status !== 'PENDING_PAY') return ''
  const seconds = paymentSeconds(order, now)
  if (seconds == null) return '缺少支付截止时间，请联系门店核对'
  if (!seconds) return '支付时间已过，等待订单更新'
  return '剩余支付时间 ' + Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0')
}
