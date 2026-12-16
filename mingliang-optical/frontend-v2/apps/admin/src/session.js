import { reactive } from 'vue'
import { createApi, hasToken, loadSession, saveSession, clearSession, onUnauthorized, tokenKey } from '@ml/api'
import { ADMIN_VIEWS } from '@ml/shared'

/** 管理端登录态：作用域 admin */
export const SCOPE = 'admin'
export const api = createApi(SCOPE)

const VIEW_KEY = 'ml.admin.view'

/**
 * 视角 ↔ 后端角色：视角不是自由开关，必须由账号角色推导。
 * 否则改一下 localStorage 就能用运营账号打开平台视角的页面，
 * 页面按钮看着能点，实际每个写接口都 403。
 */
const VIEW_ROLES = {
  [ADMIN_VIEWS.OPS.key]: 'HQ_OPS',
  [ADMIN_VIEWS.PLATFORM.key]: 'SYS_ADMIN'
}

function rolesCanUseView(roles, key) {
  const role = VIEW_ROLES[key]
  return Boolean(role && Array.isArray(roles) && roles.includes(role))
}

/** localStorage 里的视角可能是上一个账号留下的，或被人为改过，必须按当前角色复核 */
function readStoredView(user) {
  const stored = localStorage.getItem(VIEW_KEY) || ''
  if (!stored) return ''
  if (rolesCanUseView(user?.roles, stored)) return stored
  localStorage.removeItem(VIEW_KEY)
  return ''
}

/** 账号是否具备进入管理端的角色（总部运营 / 系统管理员） */
export function hasAdminRole(user = session.user) {
  const roles = user?.roles || []
  return roles.includes('HQ_OPS') || roles.includes('SYS_ADMIN')
}

const currentUser = loadSession(SCOPE)

export const session = reactive({
  user: currentUser,
  authed: hasToken(SCOPE),
  // 单角色固定视角；双角色沿用上次有效选择，首次默认运营视角。
  view: readStoredView(currentUser) || (currentUser?.roles?.includes('HQ_OPS') ? 'OPS' : '')
})

/** 当前账号是否可以进入某个视角 */
export function canUseView(key) {
  return rolesCanUseView(session.user?.roles, key)
}

export function signIn(data) {
  saveSession(SCOPE, data)
  session.user = data
  session.authed = true

  const roles = data.roles || []
  const canOps = roles.includes('HQ_OPS')
  const canPlatform = roles.includes('SYS_ADMIN')

  if (canOps && canPlatform) {
    const remembered = readStoredView(data)
    setView(remembered || ADMIN_VIEWS.OPS.key)
  } else if (canPlatform) {
    setView(ADMIN_VIEWS.PLATFORM.key)
  } else if (canOps) {
    setView(ADMIN_VIEWS.OPS.key)
  } else {
    // 非总部/平台角色不落座，交由登录页拦截，避免进入管理端后接口全 403
    session.view = ''
    localStorage.removeItem(VIEW_KEY)
  }
}

/** 设置视角；账号没有对应角色时拒绝并返回 false */
export function setView(key) {
  if (!canUseView(key)) return false
  session.view = key
  localStorage.setItem(VIEW_KEY, key)
  return true
}

export function signOut() {
  const token = localStorage.getItem(tokenKey(SCOPE))
  if (token) {
    api.http
      .post('/user/logout', null, { headers: { Authorization: `Bearer ${token}` } })
      .catch(() => {})
  }
  clearSession(SCOPE)
  localStorage.removeItem(VIEW_KEY)
  session.user = null
  session.authed = false
  session.view = ''
}

// 401：令牌失效时走完整的 signOut，视角、菜单权限一并复位
onUnauthorized(SCOPE, () => signOut())

export function viewMeta() {
  return ADMIN_VIEWS[session.view] || null
}

export function needsViewChoice() {
  const roles = session.user?.roles || []
  return session.authed && !session.view && roles.includes('HQ_OPS') && roles.includes('SYS_ADMIN')
}

/** 只有同时具备两个视角的账号才需要「切换视角」 */
export function canSwitchView() {
  const roles = session.user?.roles || []
  return roles.includes('HQ_OPS') && roles.includes('SYS_ADMIN')
}

/**
 * 重新拉取 /user/me，刷新账号信息与 menus。
 * 登录响应里虽然带了 menus，但菜单可能被管理员改动、临时岗位可能到期，
 * 所以进入管理端后、切换视角后都要重新拉一次，导航始终以数据库为准。
 */
export async function refreshProfile() {
  try {
    const id = session.user?.sessionId
    const data = await api.auth.me()
    if (!session.authed || session.user?.sessionId !== id) return null
    saveSession(SCOPE, data)
    session.user = data
    session.authed = true
    // 角色可能被撤销、临时岗位可能到期：已选视角不再合法就清掉，交回路由守卫处理
    if (session.view && !canUseView(session.view)) {
      session.view = ''
      localStorage.removeItem(VIEW_KEY)
    }
    return data
  } catch (error) {
    if (error?.code === 401) {
      signOut()
    }
    throw error
  }
}

/** 扁平化菜单树，用于按 perm 判断菜单授权 */
function flattenMenus(menus, result = []) {
  if (!Array.isArray(menus)) return result
  for (const menu of menus) {
    if (!menu) continue
    result.push(menu)
    flattenMenus(menu.children, result)
  }
  return result
}

/**
 * 当前账号在 sys_menu 里是否拥有某个菜单权限。
 * SYS_ADMIN 视为拥有全部菜单（平台管理员本就用于配置菜单）。
 */
export function hasMenuPerm(perm) {
  if (!perm) return true
  const roles = session.user?.roles || []
  if (roles.includes('SYS_ADMIN')) return true
  return flattenMenus(session.user?.menus).some((menu) => menu.perm === perm)
}

/** 命中任意一个菜单权限即可（一个页面可能由多个菜单入口对应） */
export function hasAnyMenuPerm(perms) {
  if (!Array.isArray(perms) || perms.length === 0) return true
  return perms.some((perm) => hasMenuPerm(perm))
}
