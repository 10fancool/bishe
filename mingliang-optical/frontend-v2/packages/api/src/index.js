import axios from 'axios'
import { readAvailability, readSpecifications } from './checkout.js'

/**
 * 统一接口层。
 *
 * 三端各自创建实例，登录态互不干扰：
 * token 与用户信息按 scope 前缀存放（ml.customer.token / ml.console.token / ml.admin.token）。
 * 旧版只有一个全局 token，同一浏览器先后登录两个端会互相覆盖，
 * 演示时在端之间切换会出现"怎么还是上一个人的菜单"。
 */

export class ApiError extends Error {
  constructor(message, code) {
    super(message || '请求失败')
    this.name = 'ApiError'
    this.code = code
    this.accepted = code === 503 && /已受理/.test(message)
  }
}

const TOKEN_BASE = 'ml'

/**
 * 401 的统一出口。
 *
 * 拦截器 401 时只会清 localStorage，但各端的登录态还有一份响应式副本（session.user /
 * session.authed）。只清存储不通知应用层，就会出现「顶栏还显示用户名、页面却一直发不带
 * token 的请求」——第二次请求拿到的是网关的「未登录或登录已失效」，看起来像后端坏了。
 * 各端在 session.js 里注册自己的复位逻辑。
 */
const unauthorizedHandlers = new Map()

export function onUnauthorized(scope, handler) {
  if (typeof handler === 'function') unauthorizedHandlers.set(scope, handler)
}

export function tokenKey(scope) {
  return `${TOKEN_BASE}.${scope}.token`
}

export function userKey(scope) {
  return `${TOKEN_BASE}.${scope}.user`
}

export function saveSession(scope, data) {
  // 合并保存：/user/me 续签时只带 token/sessionId、refreshToken 为 null，
  // 如果直接覆盖，静默刷新所需的那份 refresh token 就丢了。
  const stored = loadSession(scope)
  const previous = stored && (!data?.sessionId || stored.sessionId === data.sessionId) ? stored : {}
  const merged = { ...previous, ...(data || {}) }
  if (data && (data.refreshToken === null || data.refreshToken === undefined)) {
    merged.refreshToken = previous.refreshToken ?? null
  }
  if (data && (data.sessionId === null || data.sessionId === undefined)) {
    merged.sessionId = previous.sessionId ?? null
  }
  if (merged.token) localStorage.setItem(tokenKey(scope), merged.token)
  localStorage.setItem(userKey(scope), JSON.stringify(merged))
}

export function loadSession(scope) {
  try {
    return JSON.parse(localStorage.getItem(userKey(scope)) || 'null')
  } catch {
    return null
  }
}

export function clearSession(scope) {
  localStorage.removeItem(tokenKey(scope))
  localStorage.removeItem(userKey(scope))
}

export function hasToken(scope) {
  return Boolean(localStorage.getItem(tokenKey(scope)))
}

/** 浏览器下载后端返回的 Blob（CSV/Excel） */
export function downloadBlob(blob, filename) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

/**
 * 静默刷新：access token 过期时用 refresh token 换一张新令牌。
 * 三端共用同一个接口，但 scope 不同，pending 必须按 scope 分开，
 * 否则一个端刷新成功会把另一个端正在等待的 promise 串掉。
 */
const refreshInFlight = new Map()

function apiError(error) {
  if (error instanceof ApiError) return error
  const body = error.response?.data
  return new ApiError(body?.msg || error.message || '网络异常，请稍后重试',
    body?.code || error.response?.status)
}

function refreshSession(scope, previous) {
  const { refreshToken } = previous
  if (!refreshToken) throw new ApiError('登录已失效，请重新登录', 401)
  const current = refreshInFlight.get(scope)
  if (current?.key === refreshToken) return current.task

  const task = axios.post('/api/user/token/refresh', { refreshToken }, { timeout: 20000 })
    .then(({ data: body }) => {
      if (body?.code !== 0 || !body.data?.token) {
        throw new ApiError(body?.msg || '登录已失效，请重新登录', body?.code || 401)
      }
      // 退出或切换账号后，迟到的响应不能恢复旧会话。
      if (loadSession(scope)?.refreshToken !== refreshToken) {
        throw new ApiError('登录状态已变化，请刷新页面', 409)
      }
      saveSession(scope, body.data)
    })
    .finally(() => {
      if (refreshInFlight.get(scope)?.task === task) refreshInFlight.delete(scope)
    })
  refreshInFlight.set(scope, { key: refreshToken, task })
  return task
}

export function createHttp(scope) {
  const http = axios.create({ baseURL: '/api', timeout: 20000 })
  const token = () => localStorage.getItem(tokenKey(scope))
  function expire(sent) {
    if (!sent || sent !== token()) return
    clearSession(scope)
    unauthorizedHandlers.get(scope)?.()
  }

  http.interceptors.request.use((config) => {
    const user = loadSession(scope)
    config.sentToken = token()
    config.identity = user?.sessionId ?? user?.userId
    if (config.sentToken) config.headers.Authorization = 'Bearer ' + config.sentToken
    return config
  }, undefined, { synchronous: true })

  async function handle(config, error) {
    const authEndpoint = /\/user\/(login|register|token\/refresh|logout)(\?|$)/.test(config?.url || '')
    if (error.code !== 401 || authEndpoint || !config?.sentToken || error.message === '原密码不正确') throw error
    const user = loadSession(scope)
    if (!user || config.identity !== (user.sessionId ?? user.userId)) throw new ApiError('登录状态已变化，请刷新页面', 409)
    if (config.__retried) {
      expire(config.sentToken)
      throw error
    }
    // 同批次较晚返回的 401 直接使用已换发的令牌。
    if (config.sentToken === token()) {
      try {
        await refreshSession(scope, user)
      } catch (cause) {
        const failure = apiError(cause)
        if (failure.code === 401) expire(config.sentToken)
        throw failure
      }
    }
    // 重放失败交由业务页面处理，尤其是 409 和已受理的 503。
    config.__retried = true
    return http(config)
  }

  http.interceptors.response.use(
    async ({ config, data }) => {
      if (config.responseType === 'blob' && !data.type?.includes('json')) return data
      const body = config.responseType === 'blob' ? JSON.parse(await data.text()) : data
      if (typeof body?.code === 'number' && body.code !== 0) {
        return handle(config, new ApiError(body.msg, body.code))
      }
      return body?.data ?? null
    },
    (error) => handle(error.config, apiError(error))
  )
  return http
}

// 仅缓存本标签页最后一笔未确认提交的摘要和请求号，不持久化处方、备注等内容。
function withRequestId(scope, kind, create, checkStockLog) {
  const field = checkStockLog ? 'bizNo' : 'requestId'
  const key = 'ml.' + scope + '.submit.' + kind
  let last
  let pending
  async function run(payload) {
    const userId = loadSession(scope)?.userId
    const text = JSON.stringify([userId, payload])
    const digest = globalThis.crypto?.subtle
      ? Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)))).join('-')
      : null
    if (digest && !last) {
      try { last = JSON.parse(sessionStorage.getItem(key)) } catch { /* 仅内存 */ }
    }
    const fingerprint = digest ?? text
    const retry = last?.fingerprint === fingerprint
    if (!retry) {
      last = { fingerprint, requestId: kind + '-' + Date.now() + '-' + Math.random().toString(36).slice(2) }
      if (digest) {
        try { sessionStorage.setItem(key, JSON.stringify(last)) } catch { /* 仅内存 */ }
      }
    }
    // 响应丢失后先查流水，尚未查到则复用业务号，由库存服务在事务内核对。
    const recorded = retry && checkStockLog && await checkStockLog(last.requestId)
    if (loadSession(scope)?.userId !== userId) throw new ApiError('登录状态已变化，请刷新页面', 409)
    const result = recorded ? null : await create({ ...payload, [field]: last.requestId })
    last = null
    try { sessionStorage.removeItem(key) } catch { /* 仅内存 */ }
    return result
  }
  return (payload) => {
    if (payload[field]) return create(payload)
    if (pending) return Promise.reject(new ApiError('正在提交，请稍候', 429))
    pending = run(payload).finally(() => { pending = null })
    return pending
  }
}

/** 认证：三端共用，scope 不同则登录态不串 */
export function authApi(http) {
  return {
    login: (username, password) => http.post('/user/login', { username, password }),
    register: (phone, password, name) => http.post('/user/register', { phone, password, name }),
    me: () => http.get('/user/me'),
    logout: () => http.post('/user/logout'),
    changePassword: (oldPassword, newPassword) =>
      http.post('/user/password', { oldPassword, newPassword }),
    /** 登录设备会话 */
    sessions: () => http.get('/user/sessions'),
    revokeSession: (id) => http.delete(`/user/sessions/${id}`),
    revokeOtherSessions: () => http.post('/user/sessions/revoke-others')
  }
}

/** 游客可读：门店、验光师、号源 */
export function publicStoreApi(http) {
  return {
    stores: () => http.get('/store/public/stores'),
    store: (id) => http.get(`/store/public/stores/${id}`),
    optometrists: (storeId) => http.get(`/store/public/stores/${storeId}/optometrists`),
    slots: (optometristId, date) =>
      http.get('/store/public/slots', { params: { optometristId, date } }),
    /** 按日期一次性拿到所有门店的号源余量，避免按门店逐个请求 */
    availability: (date) => http.get('/store/public/availability', { params: { date } })
  }
}

/** 游客可读：商品与库存三态 */
export function publicProductApi(http) {
  return {
    list: (params) => http.get('/trade/public/products', { params }),
    specifications: (skuIds) => readSpecifications(http, skuIds),
    detail: (spuId, storeId) =>
      http.get(`/trade/public/products/${spuId}`, { params: { storeId } })
  }
}

/** 后台门店管理（店长/总部/管理员） */
export function storeApi(http) {
  return {
    list: () => http.get('/store/list'),
    detail: (id) => http.get(`/store/${id}`),
    optometrists: (id) => http.get(`/store/${id}/optometrists`),
    slots: (optometristId, date) => http.get('/store/slots', { params: { optometristId, date } }),
    recentSlotTemplate: (storeId, optometristId) => http.get('/store/slots/recent-template', { params: { storeId, optometristId } }),
    /** 号源统计视图（只读）：dateFrom/dateTo/storeId/optometristId */
    slotsSummary: (params) => http.get('/store/slots/summary', { params }),
    status: (id, value) => http.post(`/store/${id}/status`, null, { params: { value } }),
    create: (payload) => http.post('/store', payload),
    update: (id, payload) => http.put(`/store/${id}`, payload),
    remove: (id) => http.delete(`/store/${id}`),
    slotBatch: (payload) => http.post('/store/slots/batch', payload),
    slotDelete: (id) => http.delete(`/store/slots/${id}`)
  }
}

/** 验光师档案（后台维护） */
export function optometristApi(http) {
  return {
    list: (params) => http.get('/store/optometrist/list', { params }),
    detail: (id) => http.get(`/store/optometrist/${id}`),
    create: (payload) => http.post('/store/optometrist', payload),
    update: (id, payload) => http.put(`/store/optometrist/${id}`, payload),
    status: (id, value) => http.post(`/store/optometrist/${id}/status`, null, { params: { value } }),
    /** 关联员工登录账号；传 null 表示解除关联 */
    linkUser: (id, userId) =>
      http.post(`/store/optometrist/${id}/link-user`, null, { params: { userId } })
  }
}

export function optometryApi(http) {
  return {
    latestMine: () => http.get('/store/optometry/mine/latest'),
    mine: () => http.get('/store/optometry/mine'),
    detail: (id) => http.get(`/store/optometry/${id}`),
    createShare: (id) => http.post(`/store/optometry/${id}/share`),
    redeemShare: (code, storeId) => http.post('/store/optometry/share/redeem', null, { params: { code, storeId } }),
    byMember: (memberId, page, size) =>
      http.get(`/store/optometry/member/${memberId}`, { params: { page, size } }),
    create: (payload) => http.post('/store/optometry', payload),
    saveDraft: (payload) => http.post('/store/optometry/drafts', payload),
    myDrafts: () => http.get('/store/optometry/drafts/mine'),
    submitDraft: (id, version) =>
      http.post(`/store/optometry/drafts/${id}/submit`, null, { params: { version } }),
    discardDraft: (id) => http.delete(`/store/optometry/drafts/${id}`),
    pending: (page, size) => http.get('/store/optometry/review/pending', { params: { page, size } }),
    review: (id, pass, remark) =>
      http.post(`/store/optometry/${id}/review`, null, { params: { pass, remark } }),
    correct: (id, payload, reason) =>
      http.post(`/store/optometry/${id}/correct`, payload, { params: { reason } }),
    policies: () => http.get('/store/optometry/policies'),
    savePolicy: (payload) => http.post('/store/optometry/policies', payload),
    policyHistory: () => http.get('/store/optometry/policies/history')
  }
}

export function appointmentApi(http) {
  return {
    readyForExam: (params) => http.get('/store/appointments/ready-for-exam', { params }),
    visitMetrics: (params) => http.get('/store/appointments/visit-metrics', { params }),
    create: (payload) => http.post('/store/appointments', payload),
    my: (memberId, page, size) =>
      http.get('/store/appointments/my', { params: { memberId, page, size } }),
    /** 后台列表：date / status 可空 */
    list: (params) => http.get('/store/appointments', { params }),
    checkin: (id) => http.post(`/store/appointments/${id}/checkin`),
    finish: (id) => http.post(`/store/appointments/${id}/finish`),
    noShow: (id) => http.post(`/store/appointments/${id}/no-show`),
    cancel: (id, memberId) =>
      http.post(`/store/appointments/${id}/cancel`, null, { params: { memberId } }),
    reschedule: (id, payload) => http.post(`/store/appointments/${id}/reschedule`, payload)
  }
}

export function memberApi(http) {
  return {
    newToday: () => http.get('/user/member/new-today'),
    detail: (memberId) => http.get(`/user/member/${memberId}`),
    /** 传 page 时分页返回 { total, list }；不传返回数组（搜索提示等小列表） */
    points: (memberId, page, size) => http.get(`/user/member/${memberId}/points`, { params: { page, size } }),
    list: (keyword, page, size) => http.get('/user/member/list', { params: { keyword, page, size } }),
    exportCsv: (keyword) => http.get('/user/member/export', { params: { keyword }, responseType: 'blob' }),
    create: (payload) => http.post('/user/member', payload),
    update: (id, payload) => http.put(`/user/member/${id}`, payload),
    adjustPoints: (memberId, change, reason) =>
      http.post(`/user/member/${memberId}/points/adjust`, null, { params: { change, reason } })
  }
}

export function notifyApi(http) {
  return {
    /** 传 page 时分页返回 { total, list } */
    list: (memberId, page, size) => http.get('/trade/notify/list', { params: { memberId, page, size } }),
    unread: (memberId) => http.get('/trade/notify/unread', { params: { memberId } }),
    readAll: (memberId) => http.post('/trade/notify/read', null, { params: { memberId } }),
    /** 单条已读：后端同时校验 memberId 与消息 id，两个参数都要带 */
    readOne: (id, memberId) => http.post('/trade/notify/read-one', null, { params: { id, memberId } }),
    preferences: (memberId) => http.get('/trade/notify/preferences', { params: { memberId } }),
    savePreferences: (memberId, payload) =>
      http.post('/trade/notify/preferences', payload, { params: { memberId } }),
    /** 员工通知：按当前账号的门店与角色返回 */
    staffList: (page, size) => http.get('/trade/notify/staff/list', { params: { page, size } }),
    staffUnread: () => http.get('/trade/notify/staff/unread'),
    staffReadAll: () => http.post('/trade/notify/staff/read'),
    staffReadOne: (id) => http.post('/trade/notify/staff/read-one', null, { params: { id } })
  }
}

export function orderApi(http) {
  return {
    create: (payload) => http.post('/trade/orders', payload),
    list: (params) => http.get('/trade/orders', { params }),
    /** 后台分页：page/size/status/storeId/memberId */
    page: (params) => http.get('/trade/orders/page', { params }),
    exportCsv: (params) => http.get('/trade/orders/export', { params, responseType: 'blob' }),
    detail: (orderNo) => http.get(`/trade/orders/${orderNo}`),
    bindPrescription: (orderNo, prescriptionId) => http.post(`/trade/orders/${orderNo}/prescription/${prescriptionId}`),
    advance: (orderNo, target) =>
      http.post(`/trade/orders/${orderNo}/advance`, null, { params: { target } }),
    next: (orderNo) => http.get(`/trade/orders/${orderNo}/next`),
    pay: (orderNo) => http.post(`/trade/orders/${orderNo}/pay`),
    pickup: (orderNo, code) =>
      http.post(`/trade/orders/${orderNo}/pickup`, null, { params: { code } }),
    /** 订单审核（独立审核岗）：pass=true 通过、false 驳回；驳回时 remark 必填 */
    audit: (orderNo, pass, remark) =>
      http.post(`/trade/orders/${orderNo}/audit`, null, { params: { pass, remark } }),
    audits: (orderNo) => http.get(`/trade/orders/${orderNo}/audits`),
    /** 退款/退货申请：type 为 REFUND（已支付未取镜）或 RETURN（已完成） */
    requestRefund: (orderNo, payload) => http.post(`/trade/orders/${orderNo}/refund-request`, payload),
    refunds: (orderNo) => http.get(`/trade/orders/${orderNo}/refunds`),
    /** 退款待审核列表：status 可空，店长只看本店 */
    refundPage: (params) => http.get('/trade/orders/refunds/page', { params }),
    reviewRefund: (orderNo, pass, remark) =>
      http.post(`/trade/orders/${orderNo}/refund/review`, null, { params: { pass, remark } })
  }
}

/** 加工中心：六工序 */
export function labApi(http) {
  return {
    list: (params) => http.get('/trade/lab/list', { params }),
    detail: (labNo) => http.get(`/trade/lab/${labNo}`),
    nodes: (labNo) => http.get(`/trade/lab/${labNo}/nodes`),
    advance: (labNo) => http.post(`/trade/lab/${labNo}/advance`),
    fail: (labNo, reason) =>
      http.post(`/trade/lab/${labNo}/fail`, null, { params: { reason } }),
    byOrder: (orderNo) => http.get(`/trade/lab/by-order/${orderNo}`)
  }
}

/** 库存（后台） */
export function inventoryApi(http) {
  return {
    /** 传 page 时分页返回 { total, list }；filters 可带 keyword/state（服务端筛选） */
    list: (storeId, page, size, filters) =>
      http.get('/inventory/list', { params: { storeId, page, size, ...(filters || {}) } }),
    detail: (skuId, storeId) => http.get(`/inventory/sku/${skuId}`, { params: { storeId } }),
    overview: (storeId) => http.get('/inventory/report/overview', { params: { storeId } }),
    availability: (storeId, skuIds) => readAvailability(http, storeId, skuIds),
    /** filters 可带 bizType / skuId；bizNo 精确匹配 */
    logs: (bizNo, page, size, filters) =>
      http.get('/inventory/logs', { params: { bizNo, page, size, ...(filters || {}) } }),
    inbound: (payload) => http.post('/inventory/inbound', payload),
    /** 出库：报废/赠品/内部领用，必须带原因 */
    outbound: (payload) => http.post('/inventory/outbound', payload),
    /** 门店间调拨：仅总部/管理员 */
    transfer: (payload) => http.post('/inventory/transfer', payload),
    /** 盘点：把在库量改为实数，不能低于锁定量 */
    stocktake: (payload) => http.post('/inventory/stocktake', payload),
    setWarnThreshold: (skuId, storeId, threshold) => http.post(`/inventory/sku/${skuId}/warn-threshold`, null, { params: { storeId, threshold } })
  }
}

/** 商品后台维护（SPU + SKU + 图片） */
export function productAdminApi(http) {
  return {
    list: (params) => http.get('/trade/products', { params }),
    detail: (id) => http.get(`/trade/products/${id}`),
    skus: (spuId, storeId) => http.get(`/trade/products/${spuId}/skus`, { params: { storeId } }),
    create: (payload) => http.post('/trade/products', payload),
    update: (id, payload) => http.put(`/trade/products/${id}`, payload),
    createSku: (spuId, payload) => http.post(`/trade/products/${spuId}/skus`, payload),
    updateSku: (id, payload) => http.put(`/trade/products/skus/${id}`, payload),
    toggle: (id, value) => http.post(`/trade/products/${id}/status`, null, { params: { value } }),
    toggleSku: (id, value) =>
      http.post(`/trade/products/skus/${id}/status`, null, { params: { value } }),
    uploadImage: (file) => {
      const form = new FormData()
      form.append('file', file)
      return http.post('/trade/products/image', form, {
        headers: { 'Content-Type': 'multipart/form-data' }
      })
    }
  }
}

/** 优惠券：后台模板 + 顾客领取 */
export function couponApi(http) {
  return {
    templates: (page, size) => http.get('/trade/coupons/templates', { params: { page, size } }),
    createTemplate: (payload) => http.post('/trade/coupons/templates', payload),
    toggleTemplate: (id, value) =>
      http.post(`/trade/coupons/templates/${id}/status`, null, { params: { value } }),
    available: (memberId) => http.get('/trade/coupons/available', { params: { memberId } }),
    claim: (memberId, templateId) =>
      http.post('/trade/coupons/claim', null, { params: { memberId, templateId } }),
    my: (memberId, page, size) => http.get('/trade/coupons/my', { params: { memberId, page, size } })
  }
}

/** 报表 */
export function reportApi(http) {
  return {
    metrics: (params) => http.get('/trade/report/metrics', { params }),
    dashboard: (params) => http.get('/trade/report/dashboard', { params }),
    compensations: (afterId = 0) => http.get('/trade/compensations', { params: { afterId } }),
    retry: (id) => http.post('/trade/compensations/' + id + '/retry'),
    summary: (params) => http.get('/trade/report/summary', { params }),
    storeCompare: () => http.get('/trade/report/store-compare')
  }
}

/** 审计日志 */
export function auditApi(http) {
  return {
    list: (params) => http.get('/user/audit/list', { params }),
    exportCsv: (params) => http.get('/user/audit/export', { params, responseType: 'blob' })
  }
}

/** 镜架调修：顾客提交与门店受理共用 */
export function repairApi(http) {
  return {
    /** status / storeId / memberId 均可空 */
    list: (params) => http.get('/trade/repair/list', { params }),
    create: (payload) => http.post('/trade/repair', payload),
    /** 状态流转：PENDING → PROCESSING/DONE/REJECTED；PROCESSING → DONE/REJECTED */
    handle: (id, status, handler, reply) =>
      http.post(`/trade/repair/${id}/handle`, null, { params: { status, handler, reply } })
  }
}

/** 敏感访问工单：管理员提交与跟踪，店长审批 */
export function accessRequestApi(http) {
  return {
    create: (payload) => http.post('/user/access-requests', payload),
    mine: (page, size) => http.get('/user/access-requests/mine', { params: { page, size } }),
    manager: (page, size) => http.get('/user/access-requests/manager', { params: { page, size } }),
    approve: (id, comment) =>
      http.post(`/user/access-requests/${id}/approve`, null, { params: { comment } }),
    reject: (id, comment) =>
      http.post(`/user/access-requests/${id}/reject`, null, { params: { comment } }),
    revoke: (id) => http.post(`/user/access-requests/${id}/revoke`)
  }
}

/** 账号与授权（平台视角） */
export function userAdminApi(http) {
  return {
    users: (page, size) => http.get('/user/admin/users', { params: { page, size } }),
    create: (payload) => http.post('/user/admin/users', payload),
    transferStore: (id, storeId) =>
      http.post(`/user/admin/users/${id}/store`, null, { params: { storeId } }),
    grantPermanentRole: (id, roleCode) =>
      http.post(`/user/admin/users/${id}/roles/permanent`, null, { params: { roleCode } }),
    revokePermanentRole: (id, roleCode) =>
      http.delete(`/user/admin/users/${id}/roles/permanent`, { params: { roleCode } }),
    status: (id, enabled) =>
      http.post(`/user/admin/users/${id}/status`, null, { params: { enabled } }),
    forceLogout: (id) => http.post(`/user/admin/users/${id}/force-logout`),
    resetPassword: (id, newPassword) =>
      http.post(`/user/admin/users/${id}/password`, { newPassword }),
    grantRole: (id, payload) => http.post(`/user/admin/users/${id}/roles/grant`, payload),
    revokeRole: (id, roleCode) =>
      http.post(`/user/admin/users/${id}/roles/revoke`, null, { params: { roleCode } }),
    grantResource: (id, payload) => http.post(`/user/admin/users/${id}/resource-grants`, payload),
    revokeResource: (id, grantId) =>
      http.post(`/user/admin/users/${id}/resource-grants/${grantId}/revoke`)
  }
}

/** 角色与菜单授权管理（平台视角） */
export function roleApi(http) {
  return {
    roles: () => http.get('/user/roles'),
    menus: () => http.get('/user/roles/menus'),
    roleMenus: (roleId) => http.get(`/user/roles/${roleId}/menus`),
    updateRoleMenus: (roleId, menuIds) => http.put(`/user/roles/${roleId}/menus`, { menuIds })
  }
}

export function agentApi(http) {
  return {
    ping: () => http.get('/agent/ping'),
    tools: () => http.get('/agent/tools'),
    metrics: (params) => http.get('/agent/metrics', { params }),
    chat: (sessionId, message, { storeId, date, spuId, recordId } = {}) =>
      http.post('/agent/chat', { sessionId, message, storeId, date, spuId, recordId }, { timeout: 75000 })
  }
}

export function lensApi(http) {
  return {
    advise: (payload) => http.post('/trade/lens/advise', payload)
  }
}

/** 一次性把所有接口挂上，应用里按需取用 */
export function createApi(scope) {
  const http = createHttp(scope)
  const api = {
    http,
    auth: authApi(http),
    publicStore: publicStoreApi(http),
    publicProduct: publicProductApi(http),
    store: storeApi(http),
    optometrist: optometristApi(http),
    optometry: optometryApi(http),
    appointment: appointmentApi(http),
    member: memberApi(http),
    notify: notifyApi(http),
    order: orderApi(http),
    lab: labApi(http),
    inventory: inventoryApi(http),
    product: productAdminApi(http),
    coupon: couponApi(http),
    repair: repairApi(http),
    accessRequest: accessRequestApi(http),
    report: reportApi(http),
    audit: auditApi(http),
    userAdmin: userAdminApi(http),
    roles: roleApi(http),
    agent: agentApi(http),
    lens: lensApi(http)
  }
  for (const kind of ['order', 'appointment', 'repair']) {
    api[kind].create = withRequestId(scope, kind, api[kind].create)
  }
  for (const kind of ['inbound', 'outbound', 'stocktake', 'transfer']) {
    api.inventory[kind] = withRequestId(scope, kind, api.inventory[kind], async no => {
      const logs = await api.inventory.logs(no, 1, 1)
      return logs?.list?.some(row => row.bizNo === no)
    })
  }
  return api
}
