import { createRouter, createWebHistory } from 'vue-router'
import {
  session,
  needsViewChoice,
  canUseView,
  hasAdminRole,
  hasAnyMenuPerm,
  setView
} from '@/session'
import { ADMIN_VIEWS } from '@ml/shared'

const OPS = ADMIN_VIEWS.OPS.key
const PLATFORM = ADMIN_VIEWS.PLATFORM.key

/**
 * 路由三元约束：
 *   views —— 允许进入的视角（一个页面可能两个视角都能看，如审计日志）
 *   perms —— 对应的 sys_menu 权限码；数据库撤掉菜单授权后，直接输 URL 也进不来
 *
 * 权限只作为「入口可见性」校验，真正的数据权限仍由后端接口把关。
 */
const routes = [
  { path: '/login', name: 'login', component: () => import('@/views/Login.vue') },
  {
    path: '/',
    component: () => import('@/layout/AdminLayout.vue'),
    children: [
      { path: '', redirect: '/home' },
      {
        path: 'home',
        name: 'home',
        component: () => import('@/views/Home.vue'),
        meta: { auth: true, title: '概览' }
      },
      {
        path: 'products',
        name: 'products',
        component: () => import('@/views/Products.vue'),
        meta: { auth: true, views: [OPS], perms: ['product:manage', 'product:list'], title: '商品管理' }
      },
      {
        path: 'stores',
        name: 'stores',
        component: () => import('@/views/Stores.vue'),
        meta: { auth: true, views: [OPS], perms: ['store:list'], title: '门店管理' }
      },
      {
        path: 'slots',
        name: 'slots',
        component: () => import('@/views/Slots.vue'),
        meta: { auth: true, views: [OPS], perms: ['schedule:list'], title: '排班号源' }
      },
      {
        path: 'members',
        name: 'members',
        component: () => import('@/views/Members.vue'),
        meta: { auth: true, views: [OPS], perms: ['member:list'], title: '会员管理' }
      },
      {
        path: 'coupons',
        name: 'coupons',
        component: () => import('@/views/Coupons.vue'),
        meta: { auth: true, views: [OPS], perms: ['coupon:manage'], title: '优惠券模板' }
      },
      {
        path: 'report',
        name: 'report',
        component: () => import('@/views/Report.vue'),
        meta: { auth: true, views: [OPS], perms: ['report:view'], title: '营收报表' }
      },
      {
        path: 'users',
        name: 'users',
        component: () => import('@/views/Users.vue'),
        // 账号与授权：运营视角（HQ_OPS，全部门店）与平台视角（SYS_ADMIN）都可达；
        // 按钮级差异由后端角色控制（启停仅 SYS_ADMIN，强退/临时授权 HQ 可用）。
        meta: { auth: true, views: [OPS, PLATFORM], perms: ['system:user:list'], title: '账号与授权' }
      },
      {
        path: 'audit',
        name: 'audit',
        component: () => import('@/views/Audit.vue'),
        // 后端 AuditController 本身允许 HQ_OPS 查询，运营视角开放只读审计
        meta: {
          auth: true,
          views: [OPS, PLATFORM],
          perms: ['audit:list'],
          title: '审计日志'
        }
      },
      {
        path: 'roles',
        name: 'roles',
        component: () => import('@/views/Roles.vue'),
        meta: { auth: true, views: [PLATFORM], perms: ['system:role:list'], title: '角色管理' }
      },
      {
        path: 'policies',
        name: 'policies',
        component: () => import('@/views/Policies.vue'),
        meta: {
          auth: true,
          views: [PLATFORM],
          perms: ['optometry:policy'],
          title: '字段策略'
        }
      }
    ]
  },
  { path: '/:pathMatch(.*)*', redirect: '/home' }
]

// 路由基路径跟随构建时的 base（本地 '/'，公网演示 '/admin/'）
const router = createRouter({ history: createWebHistory(import.meta.env.BASE_URL), routes })

router.beforeEach((to) => {
  if (to.meta.auth && !session.authed) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  // 管理端只服务于总部运营 / 系统管理员，其他岗位请走门店工作台
  if (to.meta.auth && !hasAdminRole()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  // 同时持有两个角色的账号：首次进入默认运营视角（顶栏可切换）。
  // 不再送回登录页选视角——登录流程本身已保证视角由角色推导，这里兜底补默认值。
  if (to.meta.auth && needsViewChoice()) {
    setView(OPS)
  }

  const views = to.meta.views || []
  if (views.length > 0) {
    if (!session.view) {
      return { path: '/home', query: { denied: to.fullPath } }
    }
    // 视角不叠加：运营视角默认打不开平台页，平台视角也打不开运营页；
    // 审计日志是显式允许双视角的例外（views 里同时列了两个）。
    if (!views.includes(session.view)) {
      return { path: '/home', query: { denied: to.fullPath } }
    }
    // 视角必须由角色推导：防 localStorage 被篡改后用运营账号进入平台视角
    if (!views.some((view) => canUseView(view))) {
      return { path: '/home', query: { denied: to.fullPath } }
    }
  }

  // 菜单授权守卫：sys_menu 里没有这个 perm，直接输 URL 也进不去。
  // menus 尚未加载时放行（布局层会 refreshProfile 后重建导航，接口仍会兜底鉴权）。
  if (to.meta.perms && session.user?.menus?.length && !hasAnyMenuPerm(to.meta.perms)) {
    return { path: '/home', query: { denied: to.fullPath, reason: 'menu' } }
  }

  if (to.name === 'login' && session.authed && hasAdminRole() && !needsViewChoice()) {
    return { path: '/home' }
  }
  return true
})

export default router
