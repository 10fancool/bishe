import { ADMIN_VIEWS } from '@ml/shared'

/**
 * 菜单映射表：sys_menu 的 perm / path → 本端路由。
 *
 * 导航规则（关键）：
 *   1. 必须出现在后端 /user/me 返回的 menus 里；
 *   2. 必须有本端已实现的路由；
 *   3. 必须属于当前视角（OPS 运营 / PLATFORM 平台）。
 * 三者同时满足才渲染，所以「菜单由数据库驱动」，删掉 sys_role_menu 里的授权，
 * 导航里对应入口就会消失，不需要改前端代码。
 */
export const MENU_ROUTES = [
  {
    to: '/home',
    label: '概览',
    labels: { [ADMIN_VIEWS.OPS.key]: '运营概览', [ADMIN_VIEWS.PLATFORM.key]: '平台概览' },
    views: [ADMIN_VIEWS.OPS.key, ADMIN_VIEWS.PLATFORM.key],
    perms: ['dashboard:view'],
    paths: ['/dashboard']
  },
  {
    to: '/products',
    label: '商品管理',
    views: [ADMIN_VIEWS.OPS.key],
    perms: ['product:manage', 'product:list'],
    paths: ['/trade/product']
  },
  {
    to: '/stores',
    label: '门店管理',
    views: [ADMIN_VIEWS.OPS.key],
    perms: ['store:list'],
    paths: ['/store/list']
  },
  {
    to: '/slots',
    label: '排班号源',
    views: [ADMIN_VIEWS.OPS.key],
    perms: ['schedule:list'],
    paths: ['/store/schedule']
  },
  {
    to: '/members',
    label: '会员管理',
    views: [ADMIN_VIEWS.OPS.key],
    perms: ['member:list'],
    paths: ['/member/list']
  },
  {
    to: '/coupons',
    label: '优惠券模板',
    views: [ADMIN_VIEWS.OPS.key],
    perms: ['coupon:manage'],
    paths: ['/trade/coupon']
  },
  {
    to: '/report',
    label: '营收报表',
    views: [ADMIN_VIEWS.OPS.key],
    perms: ['report:view'],
    paths: ['/report']
  },
  {
    to: '/users',
    label: '账号与授权',
    // 运营视角（HQ_OPS）可管理账号与临时授权；启停账号等平台级动作仅 SYS_ADMIN
    views: [ADMIN_VIEWS.OPS.key, ADMIN_VIEWS.PLATFORM.key],
    perms: ['system:user:list'],
    paths: ['/system/user']
  },
  {
    to: '/audit',
    label: '审计日志',
    // 总部运营可查看只读审计（后端同样允许 HQ_OPS 查询），平台视角亦可
    views: [ADMIN_VIEWS.OPS.key, ADMIN_VIEWS.PLATFORM.key],
    perms: ['audit:list'],
    paths: ['/audit/list']
  },
  {
    // 角色管理：FR-OPS-07 落点，管理端导航/路由守卫的授权编辑入口
    to: '/roles',
    label: '角色管理',
    views: [ADMIN_VIEWS.PLATFORM.key],
    perms: ['system:role:list'],
    paths: ['/system/role']
  },
  {
    // 字段披露策略按「岗位（角色）」配置，是平台治理的隐私配置页
    to: '/policies',
    label: '字段策略',
    views: [ADMIN_VIEWS.PLATFORM.key],
    perms: ['optometry:policy'],
    paths: ['/store/optometry/policies']
  }
]

const ROUTE_PRESENTATION = {
  '/home': { icon: 'House', group: '工作概览' },
  '/products': { icon: 'Goods', group: '经营管理' },
  '/stores': { icon: 'Shop', group: '经营管理' },
  '/slots': { icon: 'Calendar', group: '经营管理' },
  '/members': { icon: 'User', group: '经营管理' },
  '/coupons': { icon: 'Tickets', group: '经营管理' },
  '/report': { icon: 'TrendCharts', group: '经营管理' },
  '/users': { icon: 'Avatar', group: '平台治理' },
  '/roles': { icon: 'Key', group: '平台治理' },
  '/audit': { icon: 'Monitor', group: '平台治理' },
  '/policies': { icon: 'Lock', group: '平台治理' }
}

function normalizePath(path) {
  const value = String(path || '').trim()
  if (!value || value === '/') return value
  return value.replace(/\/+$/, '')
}

export function flattenMenus(menus, result = []) {
  if (!Array.isArray(menus)) return result
  for (const menu of menus) {
    if (!menu) continue
    result.push(menu)
    if (Array.isArray(menu.children) && menu.children.length) {
      flattenMenus(menu.children, result)
    }
  }
  return result
}

function matchRoute(menu) {
  const perm = String(menu.perm || '').trim()
  const path = normalizePath(menu.path)
  return MENU_ROUTES.find((route) => {
    if (perm && route.perms.includes(perm)) return true
    return Boolean(path && route.paths.map(normalizePath).includes(path))
  })
}

/** 由 menus 树 + 当前视角生成导航项；顺序沿用后端 sort 展开后的顺序 */
export function buildNav(menus, view) {
  if (!view) return []
  const items = []
  const seen = new Set()
  for (const menu of flattenMenus(menus)) {
    // type 2 是按钮级权限，不参与导航
    if (Number(menu.type) === 2) continue
    const route = matchRoute(menu)
    if (!route || !route.views.includes(view) || seen.has(route.to)) continue
    seen.add(route.to)
    items.push({
      to: route.to,
      path: route.to,
      label: route.labels?.[view] || route.label,
      menuName: menu.name || '',
      perm: menu.perm || '',
      ...ROUTE_PRESENTATION[route.to]
    })
  }
  return items
}

/** 当前视角下、数据库中存在的菜单是否还有未实现路由的项（用于空态提示） */
export function unmatchedMenus(menus, view) {
  if (!view) return []
  return flattenMenus(menus).filter((menu) => {
    if (Number(menu.type) === 2) return false
    const route = matchRoute(menu)
    return !route || !route.views.includes(view)
  })
}
