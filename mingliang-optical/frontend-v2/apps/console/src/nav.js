/**
 * 门店工作台路由和导航使用登录返回的 sys_menu 权限树。
 */
export const NAV_ITEMS = [
  { to: '/todo', name: 'todo', label: '今日待办', icon: 'House', group: '今日工作', menu: '/console/todo' },
  { to: '/appointments', name: 'appointments', label: '预约管理', icon: 'Calendar', group: '前台与验光', menu: '/console/appointments' },
  { to: '/delegated-order', name: 'delegated-order', label: '代客下单', icon: 'EditPen', group: '前台与验光', menu: '/console/delegated-order' },
  { to: '/schedule', name: 'schedule', label: '号源管理', icon: 'Tickets', group: '前台与验光', menu: '/console/schedule' },
  { to: '/optometry', name: 'optometry', label: '验光工作台', icon: 'Aim', group: '前台与验光', menu: '/console/optometry' },
  { to: '/review', name: 'review', label: '处方复核', icon: 'Review', group: '前台与验光', menu: '/console/review' },
  { to: '/lab', name: 'lab', label: '加工看板', icon: 'Box', group: '加工与交付', menu: '/console/lab' },
  { to: '/orders', name: 'orders', label: '订单 / 审核', icon: 'ShoppingCartFull', group: '加工与交付', menu: '/console/orders' },
  { to: '/repair', name: 'repair', label: '镜架调修', icon: 'Tools', group: '加工与交付', menu: '/console/repair' },
  { to: '/inventory', name: 'inventory', label: '库存管理', icon: 'Goods', group: '加工与交付', menu: '/console/inventory' },
  { to: '/staff-grants', name: 'staff-grants', label: '员工授权', icon: 'Key', group: '门店管理', menu: '/console/staff-grants' },
  { to: '/access-approvals', name: 'access-approvals', label: '敏感访问审批', icon: 'Lock', group: '门店管理', menu: '/console/access-approvals' }
]

/** 登录返回的是菜单树，这里统一拍平成路径集合 */
export function flattenMenus(menus = []) {
  const result = []
  const walk = (list) => {
    for (const menu of list || []) {
      result.push(menu)
      if (menu.children?.length) walk(menu.children)
    }
  }
  walk(menus)
  return result
}

export function hasMenu(menus, path) {
  if (!path) return false
  return flattenMenus(menus).some((menu) => menu.path === path)
}

export function menuOf(name) {
  return NAV_ITEMS.find((item) => item.name === name)?.menu
}

export function canSeeNav(to, menus) {
  const item = NAV_ITEMS.find((entry) => entry.to === to)
  return Boolean(item) && hasMenu(menus, item.menu)
}

export function visibleNav(menus) {
  return NAV_ITEMS.filter((item) => hasMenu(menus, item.menu)).map((item) => ({
    ...item,
    path: item.to
  }))
}

/** 当前账号第一个可访问的工作台页面，用于无权限跳转兜底 */
export function defaultConsolePath(menus) {
  return visibleNav(menus)[0]?.path || null
}
