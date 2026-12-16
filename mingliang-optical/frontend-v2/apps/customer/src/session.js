import { computed, reactive } from 'vue'
import { ElMessage } from 'element-plus'
import { createApi, hasToken, loadSession, saveSession, clearSession, onUnauthorized, tokenKey, userKey } from '@ml/api'

/** 顾客端登录态：作用域 customer，与员工端互不影响 */
export const SCOPE = 'customer'
export const api = createApi(SCOPE)

export const session = reactive({
  user: loadSession(SCOPE),
  authed: hasToken(SCOPE)
})

// 其他标签页更换账号时销毁当前页面中的会员数据。令牌轮换不打断同一账号的操作。
window.addEventListener('storage', event => {
  if (event.storageArea !== localStorage || (event.key && event.key !== userKey(SCOPE))) return
  const next = loadSession(SCOPE)
  if (next?.userId !== session.user?.userId || next?.memberId !== session.user?.memberId) {
    session.user = null
    session.authed = false
    window.location.reload()
  }
})

let lastExpiredNotice = 0

/**
 * 令牌失效（401）时必须把响应式登录态一起复位：
 * 只清 localStorage 的话，顶栏继续显示用户名、页面继续按"已登录"发请求，
 * 但请求已经不带 token，顾客只会看到"未登录或登录已失效"这种自相矛盾的提示。
 */
onUnauthorized(SCOPE, () => {
  session.user = null
  session.authed = false
  const now = Date.now()
  if (now - lastExpiredNotice > 2000) {
    lastExpiredNotice = now
    ElMessage.warning('登录已过期，请重新登录')
  }
})

export function signIn(data) {
  saveSession(SCOPE, data)
  session.user = data
  session.authed = true
}

export function signOut() {
  const token = localStorage.getItem(tokenKey(SCOPE))
  if (token) {
    api.http
      .post('/user/logout', null, { headers: { Authorization: `Bearer ${token}` } })
      .catch(() => {})
  }
  clearSession(SCOPE)
  session.user = null
  session.authed = false
}

export const isCustomer = computed(() => hasCustomerRole())
export const displayName = computed(() => session.user?.realName || session.user?.username || '')

export function hasCustomerRole(user = session.user) {
  const roles = user?.roles || []
  return !!user?.memberId && roles.length === 1 && roles[0] === 'CONSUMER'
}
