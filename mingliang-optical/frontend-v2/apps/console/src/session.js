import { computed, reactive } from 'vue'
import { roleNames } from '@ml/shared'
import { createApi, hasToken, loadSession, saveSession, clearSession, onUnauthorized, tokenKey } from '@ml/api'

/** 店铺端登录态：作用域 console，与顾客端/管理端隔离 */
export const SCOPE = 'console'
export const api = createApi(SCOPE)

export const session = reactive({
  user: loadSession(SCOPE),
  authed: hasToken(SCOPE)
})

// 401：令牌失效时同步清掉响应式登录态，避免顶栏还显示已登录、接口却一直 401
onUnauthorized(SCOPE, () => {
  session.user = null
  session.authed = false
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

export const isHQ = computed(() => hasAnyRole(['HQ_OPS', 'SYS_ADMIN']))
export const roleLabel = computed(() => roleNames(session.user?.roles) || session.user?.roleName || session.user?.role || '')

export function hasConsoleRole(user = session.user) {
  const roles = user?.roles || []
  return roles.some((r) => ['SALES', 'OPTOMETRY', 'LAB', 'QC', 'STORE_MGR', 'ORDER_AUDIT', 'HQ_OPS', 'SYS_ADMIN'].includes(r))
}

export function hasAnyRole(codes) {
  const roles = session.user?.roles || []
  return codes.some((c) => roles.includes(c))
}
