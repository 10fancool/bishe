import { createRouter, createWebHistory } from 'vue-router'
import { session, hasCustomerRole } from '@/session'

const routes = [
  { path: '/', redirect: '/home' },
  { path: '/login', name: 'login', component: () => import('@/views/Login.vue'), meta: { guestOnly: true } },
  // 游客可访问：无需登录也能看门店与商品
  { path: '/home', name: 'home', component: () => import('@/views/Home.vue') },
  { path: '/shop', name: 'shop', component: () => import('@/views/Shop.vue') },
  // 需要登录
  { path: '/orders', name: 'orders', component: () => import('@/views/Orders.vue'), meta: { auth: true } },
  {
    path: '/orders/:orderNo',
    name: 'order-detail',
    component: () => import('@/views/OrderDetail.vue'),
    meta: { auth: true }
  },
  { path: '/checkout', name: 'checkout', component: () => import('@/views/Checkout.vue'), meta: { auth: true } },
  { path: '/report', name: 'report', component: () => import('@/views/Report.vue'), meta: { auth: true } },
  { path: '/points', name: 'points', component: () => import('@/views/Points.vue'), meta: { auth: true } },
  { path: '/coupons', name: 'coupons', component: () => import('@/views/Coupons.vue'), meta: { auth: true } },
  { path: '/messages', name: 'messages', component: () => import('@/views/Messages.vue'), meta: { auth: true } },
  { path: '/preferences', name: 'preferences', component: () => import('@/views/Preferences.vue'), meta: { auth: true } },
  { path: '/repairs', name: 'repairs', component: () => import('@/views/Repairs.vue'), meta: { auth: true } },
  { path: '/booking', name: 'booking', component: () => import('@/views/Booking.vue'), meta: { auth: true } },
  { path: '/:pathMatch(.*)*', redirect: '/home' }
]

const router = createRouter({
  // 用构建时的 base 作为路由基路径：本地/独立部署是 '/'，
  // 公网演示（tunnel/ 目录下的统一入口）会构建到 '/customer/'，两者共用同一份代码。
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach((to) => {
  // 前端守卫只负责体验，真正的裁决在服务端
  if (to.meta.auth && (!session.authed || !hasCustomerRole())) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.guestOnly && session.authed && hasCustomerRole()) {
    return { path: '/home' }
  }
  return true
})

export default router
