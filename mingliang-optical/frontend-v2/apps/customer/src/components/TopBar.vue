<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Calendar, Goods, House, List, User } from '@element-plus/icons-vue'
import SessionDialog from '@ml/ui/components/SessionDialog.vue'
import { api, isCustomer, session, signOut } from '@/session'
import { resolveStoreId, selectStore, selectedStoreId } from '@/storePref'

const router = useRouter()
const accountMenu = ref(null)
const mobileLinks = [
  { to: '/home', label: '首页', icon: House },
  { to: '/shop', label: '选镜', icon: Goods },
  { to: '/booking', label: '预约', icon: Calendar },
  { to: '/orders', label: '订单', icon: List }
]
const stores = ref([])
const sessionsVisible = ref(false)
const passwordVisible = ref(false)
const passwordSaving = ref(false)
const passwordFormRef = ref(null)
const passwordForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const passwordRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [{ required: true, min: 8, message: '新密码至少 8 位', trigger: 'blur' }],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_rule, value, callback) =>
        value === passwordForm.newPassword ? callback() : callback(new Error('两次输入的新密码不一致')),
      trigger: 'blur'
    }
  ]
}

async function submitPassword() {
  if (passwordSaving.value) return
  if (!passwordFormRef.value) return
  const valid = await passwordFormRef.value.validate().catch(() => false)
  if (!valid) return
  passwordSaving.value = true
  try {
    await api.auth.changePassword(passwordForm.oldPassword, passwordForm.newPassword)
    ElMessage.success('密码已修改，请用新密码重新登录')
    passwordVisible.value = false
    signOut()
    router.push('/login')
  } catch (e) {
    ElMessage.error(e?.message || '修改密码失败')
  } finally {
    passwordSaving.value = false
  }
}
// 与选镜页共用同一个门店 ref，切换后商品库存会同步刷新
const storeId = selectedStoreId
const account = computed(() => session.user?.realName || session.user?.username || '')
function changeStore(id) { selectStore(id) }
function handleCommand(command) {
  if (command === 'logout' || command === 'switch') { signOut(); router.push(command === 'switch' ? '/login' : '/home') }
  if (command === 'report') router.push('/report')
  if (command === 'orders') router.push('/orders')
  if (command === 'coupons') router.push('/coupons')
  if (command === 'points') router.push('/points')
  if (command === 'preferences') router.push('/preferences')
  if (command === 'repairs') router.push('/repairs')
  if (command === 'sessions') sessionsVisible.value = true
  if (command === 'password') {
    Object.assign(passwordForm, { oldPassword: '', newPassword: '', confirmPassword: '' })
    passwordVisible.value = true
  }
}
onMounted(async () => {
  try {
    stores.value = await api.publicStore.stores() || []
    const resolved = resolveStoreId(stores.value, storeId.value)
    if (resolved) selectStore(resolved)
  } catch { /* 游客页面不因门店选择器失败而阻断 */ }
})
</script>

<template>
  <header class="top"><div class="inner">
    <RouterLink to="/home" class="brand"><span class="mark" /><span>明亮视光</span></RouterLink>
    <nav class="nav"><RouterLink to="/home">首页</RouterLink><RouterLink to="/shop">选镜</RouterLink><RouterLink to="/booking">预约验光</RouterLink><RouterLink to="/report">验光报告</RouterLink><RouterLink to="/orders">我的订单</RouterLink><RouterLink to="/coupons">优惠券</RouterLink></nav>
    <div class="right">
      <el-select v-if="stores.length" :model-value="storeId" size="small" class="store-select" placeholder="选择门店" @change="changeStore"><el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" /></el-select>
<el-dropdown v-if="session.authed && isCustomer" ref="accountMenu" trigger="click" @command="handleCommand"><button class="account" aria-label="账号菜单"><span class="avatar">{{ account.slice(0, 1) }}</span><span>{{ account }}</span></button><template #dropdown><el-dropdown-menu><el-dropdown-item command="report">我的验光</el-dropdown-item><el-dropdown-item command="orders">我的订单</el-dropdown-item><el-dropdown-item command="coupons">我的优惠券</el-dropdown-item><el-dropdown-item command="points">我的积分</el-dropdown-item><el-dropdown-item command="repairs">镜架调修</el-dropdown-item><el-dropdown-item command="preferences">通知偏好</el-dropdown-item><el-dropdown-item command="sessions">登录设备</el-dropdown-item><el-dropdown-item command="password">修改密码</el-dropdown-item><el-dropdown-item command="switch">切换账号</el-dropdown-item><el-dropdown-item divided command="logout">退出登录</el-dropdown-item></el-dropdown-menu></template></el-dropdown>
      <RouterLink v-else to="/login" class="login-link">登录 / 注册</RouterLink>
    </div>
  </div></header>

  <nav class="mobile-nav" aria-label="顾客端导航">
    <RouterLink v-for="link in mobileLinks" :key="link.to" :to="link.to">
      <el-icon aria-hidden="true"><component :is="link.icon" /></el-icon>{{ link.label }}
    </RouterLink>
    <button v-if="session.authed && isCustomer" type="button" @click="accountMenu?.handleOpen()">
      <el-icon aria-hidden="true"><User /></el-icon>我的
    </button>
    <RouterLink v-else to="/login"><el-icon aria-hidden="true"><User /></el-icon>我的</RouterLink>
  </nav>

  <SessionDialog v-model="sessionsVisible" :api="api" />

  <el-dialog v-model="passwordVisible" title="修改密码" width="440px" destroy-on-close>
    <el-form ref="passwordFormRef" :model="passwordForm" :rules="passwordRules" label-position="top">
      <el-form-item label="原密码" prop="oldPassword">
        <el-input v-model="passwordForm.oldPassword" type="password" show-password placeholder="请输入当前密码" />
      </el-form-item>
      <el-form-item label="新密码" prop="newPassword">
        <el-input v-model="passwordForm.newPassword" type="password" show-password placeholder="至少 8 位" />
      </el-form-item>
      <el-form-item label="确认新密码" prop="confirmPassword">
        <el-input v-model="passwordForm.confirmPassword" type="password" show-password placeholder="再次输入新密码" />
      </el-form-item>
      <p class="pwd-hint">修改成功后会在所有设备退出登录，需要用新密码重新登录。</p>
    </el-form>
    <template #footer>
      <el-button @click="passwordVisible = false">取消</el-button>
      <el-button type="primary" :loading="passwordSaving" @click="submitPassword">确认修改</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.top {
  position: sticky;
  top: 0;
  z-index: 30;
  border-bottom: 1px solid var(--ml-line);
  background: var(--ml-glass);
  backdrop-filter: var(--ml-blur);
  -webkit-backdrop-filter: var(--ml-blur);
}
.inner { width: min(1160px, calc(100% - 32px)); height: 64px; margin: 0 auto; display: flex; align-items: center; gap: 24px; }
.brand { display: flex; align-items: center; gap: 9px; color: var(--ml-ink); text-decoration: none; font-size: 16px; font-weight: 600; letter-spacing: var(--ml-tracking-title); white-space: nowrap; }
.mark { width: 25px; height: 25px; border: 7px solid var(--ml-brand); border-radius: 50%; box-shadow: inset 0 0 0 2px #fff; }
.nav { display: flex; gap: 2px; }
.nav a { padding: 7px 11px; border-radius: 999px; color: var(--ml-ink-2); text-decoration: none; font-size: 13px; white-space: nowrap; transition: background-color var(--ml-fast) var(--ml-ease), color var(--ml-fast) var(--ml-ease); }
.nav a:hover { background: var(--ml-surface-2); }
.nav a:active { background: var(--ml-brand-soft); }
.nav a.router-link-active { background: var(--ml-brand-soft); color: var(--ml-brand); }
.right { margin-left: auto; display: flex; align-items: center; gap: 12px; }
.store-select { width: 150px; }
.account { display: flex; align-items: center; gap: 7px; padding: 0; border: 0; background: none; color: var(--ml-ink-2); font-size: 12px; cursor: pointer; }
.avatar { display: grid; place-items: center; width: 28px; height: 28px; border-radius: 50%; background: var(--ml-brand-soft); color: var(--ml-brand); font-weight: 600; }
.login-link { color: var(--ml-brand); font-size: 13px; text-decoration: none; white-space: nowrap; transition: color var(--ml-fast) var(--ml-ease); }
.login-link:hover { color: var(--ml-brand-hover); }
.pwd-hint { margin: 4px 0 0; color: var(--ml-ink-3); font-size: 12px; line-height: 1.6; }
@media (max-width: 960px) { .inner { gap: 12px; overflow-x: auto; }.nav a { padding: 7px 8px; }.store-select { width: 120px; }.account > span:last-child { display: none; } }
.mobile-nav { display: none; }
@media (max-width: 700px) {
  .inner { height: 54px; gap: 8px; overflow: visible; }
  .brand { font-size: 14px; }
  .mark { width: 21px; height: 21px; border-width: 5px; }
  .right { min-width: 0; gap: 8px; }
  .store-select { width: min(32vw, 136px); }
  .nav { display: none; }
  .mobile-nav {
    position: fixed; inset: auto 0 0; z-index: 29; display: grid; grid-template-columns: repeat(5, minmax(0, 1fr));
    padding-bottom: env(safe-area-inset-bottom); background: var(--ml-surface); border-top: 1px solid var(--ml-line);
  }
  .mobile-nav :is(a, button) {
    display: grid; justify-items: center; align-content: center; gap: 4px; min-height: 52px;
    background: transparent; border: 0; color: var(--ml-ink-2); font: inherit; font-size: 12px; text-decoration: none;
  }
  .mobile-nav .el-icon { font-size: 18px; }
  .mobile-nav .router-link-active { color: var(--ml-brand); background: var(--ml-brand-soft); font-weight: 600; }
  :global(#app:has(.mobile-nav)) { padding-bottom: calc(53px + env(safe-area-inset-bottom)); }
}
</style>
