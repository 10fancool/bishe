import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { hasConsoleRole, session, signOut } from '@/session'
import { defaultConsolePath, hasMenu, menuOf } from '@/nav'

const routes = [
  { path: '/', redirect: '/todo' },
  { path: '/login', name: 'login', component: () => import('@/views/Login.vue'), meta: { guestOnly: true } },
  {
    path: '/todo',
    name: 'todo',
    component: () => import('@/views/Todo.vue'),
    meta: { auth: true, menu: menuOf('todo') }
  },
  {
    path: '/appointments',
    name: 'appointments',
    component: () => import('@/views/Appointments.vue'),
    meta: { auth: true, menu: menuOf('appointments') }
  },
  {
    path: '/delegated-order',
    name: 'delegated-order',
    component: () => import('@/views/DelegatedOrder.vue'),
    meta: { auth: true, menu: menuOf('delegated-order') }
  },
  {
    path: '/schedule',
    name: 'schedule',
    component: () => import('@/views/ScheduleView.vue'),
    meta: { auth: true, menu: menuOf('schedule') }
  },
  {
    path: '/optometry',
    name: 'optometry',
    component: () => import('@/views/Optometry.vue'),
    meta: { auth: true, menu: menuOf('optometry') }
  },
  {
    path: '/review',
    name: 'review',
    component: () => import('@/views/Review.vue'),
    meta: { auth: true, menu: menuOf('review') }
  },
  {
    path: '/lab',
    name: 'lab',
    component: () => import('@/views/Lab.vue'),
    meta: { auth: true, menu: menuOf('lab') }
  },
  {
    path: '/orders',
    name: 'orders',
    component: () => import('@/views/Orders.vue'),
    meta: { auth: true, menu: menuOf('orders') }
  },
  {
    path: '/inventory',
    name: 'inventory',
    component: () => import('@/views/Inventory.vue'),
    meta: { auth: true, menu: menuOf('inventory') }
  },
  {
    path: '/repair',
    name: 'repair',
    component: () => import('@/views/Repair.vue'),
    meta: { auth: true, menu: menuOf('repair') }
  },
  {
    path: '/staff-grants',
    name: 'staff-grants',
    component: () => import('@/views/StaffGrants.vue'),
    meta: { auth: true, menu: menuOf('staff-grants') }
  },
  {
    path: '/access-approvals',
    name: 'access-approvals',
    component: () => import('@/views/AccessApprovals.vue'),
    meta: { auth: true, menu: menuOf('access-approvals') }
  },
  { path: '/:pathMatch(.*)*', redirect: '/todo' }
]

// 路由基路径跟随构建时的 base（本地 '/'，公网演示 '/console/'）
const router = createRouter({ history: createWebHistory(import.meta.env.BASE_URL), routes })

/** 菜单授权为空时不能把人晾在 403 循环里，直接回登录页重新取菜单 */
function accessiblePath() {
  const path = defaultConsolePath(session.user?.menus)
  if (path) return path
  signOut()
  return '/login'
}

router.beforeEach((to) => {
  if (to.meta.auth && (!session.authed || !hasConsoleRole())) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.guestOnly && session.authed && hasConsoleRole()) {
    return { path: accessiblePath() }
  }
  // 页面访问权限与导航共用 sys_menu 授权，直接敲 URL 也不能绕过
  if (to.meta.auth && to.meta.menu && !hasMenu(session.user?.menus, to.meta.menu)) {
    ElMessage.warning('当前岗位无权访问该页面，已返回可访问页面')
    return { path: accessiblePath() }
  }
  return true
})

export default router
