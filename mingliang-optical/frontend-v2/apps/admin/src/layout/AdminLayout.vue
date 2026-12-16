<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppShell from '@ml/ui/components/AppShell.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import SessionDialog from '@ml/ui/components/SessionDialog.vue'
import { ADMIN_VIEWS, roleNames } from '@ml/shared'
import { session, signOut, setView, viewMeta, canSwitchView, refreshProfile, api } from '@/session'
import { buildNav } from '@/navigation'

const route = useRoute()
const router = useRouter()
const syncing = ref(false)
const syncError = ref('')
const meta = computed(() => viewMeta())
const account = computed(() => session.user?.realName || session.user?.username || '—')
const nav = computed(() => buildNav(session.user?.menus, session.view))
const hasMenus = computed(() => (session.user?.menus || []).length > 0)
const title = computed(() => route.name === 'home'
  ? (session.view === ADMIN_VIEWS.PLATFORM.key ? '平台概览' : '运营概览')
  : route.meta.title || meta.value?.label || '管理端')

function ensureView() {
  if (session.view) return
  const roles = session.user?.roles || []
  if (roles.includes('HQ_OPS')) setView(ADMIN_VIEWS.OPS.key)
  else if (roles.includes('SYS_ADMIN')) setView(ADMIN_VIEWS.PLATFORM.key)
}
async function syncMenus() {
  if (syncing.value) return
  syncing.value = true
  syncError.value = ''
  try { await refreshProfile(); ensureView() } catch (error) {
    if (error?.code === 401) { signOut(); router.replace({ path: '/login', query: { redirect: route.fullPath } }); return }
    syncError.value = error?.message || '菜单同步失败'
  } finally { syncing.value = false }
}
async function switchView(key) {
  if (!canSwitchView() || !setView(key)) return
  await syncMenus()
  ElMessage.success(`已切换到${ADMIN_VIEWS[key].label}`)
  // 当前页面不属于新视角时立即跳回概览，避免「切换了视角页面还停在原地」
  const views = route.meta.views || []
  if (views.length > 0 && !views.includes(key)) router.replace('/home')
}
function logout() { signOut(); router.replace('/login') }

const passwordVisible = ref(false)
const passwordSaving = ref(false)
const sessionsVisible = ref(false)
const passwordForm = ref({ oldPassword: '', newPassword: '', confirmPassword: '' })

function openPassword() {
  passwordForm.value = { oldPassword: '', newPassword: '', confirmPassword: '' }
  passwordVisible.value = true
}

async function submitPassword() {
  if (passwordSaving.value) return
  const form = passwordForm.value
  if (!form.oldPassword || !form.newPassword) {
    ElMessage.warning('请填写原密码和新密码')
    return
  }
  if (form.newPassword.length < 8) {
    ElMessage.warning('新密码至少 8 位')
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  passwordSaving.value = true
  try {
    await api.auth.changePassword(form.oldPassword, form.newPassword)
    passwordVisible.value = false
    ElMessage.success('密码已修改，请重新登录')
    logout()
  } catch (error) {
    ElMessage.error(error?.message || '修改密码失败')
  } finally {
    passwordSaving.value = false
  }
}

function handleUserCommand(command) {
  if (command === 'sync') syncMenus()
  if (command === 'password') openPassword()
  if (command === 'sessions') sessionsVisible.value = true
  if (command === 'switch' || command === 'logout') logout()
}
watch(() => route.query.denied, (denied) => { if (denied) ElMessage.warning('当前视角无权访问该页面，已返回概览') }, { immediate: true })
onMounted(async () => { ensureView(); await syncMenus() })
</script>

<template>
  <AppShell scope="admin" brand="总部管理端" :title="title" :nav="nav">
    <template #top-actions>
      <el-radio-group v-if="canSwitchView()" :model-value="session.view" size="small" @change="switchView">
        <el-radio-button :value="ADMIN_VIEWS.OPS.key">运营视角</el-radio-button>
        <el-radio-button :value="ADMIN_VIEWS.PLATFORM.key">平台视角</el-radio-button>
      </el-radio-group>
      <span v-else class="view-chip">{{ meta?.label || '管理视角' }}</span>
      <el-dropdown trigger="click" @command="handleUserCommand">
        <button class="account-trigger">
          <span class="avatar">{{ String(account).slice(0, 1) }}</span>
          <span class="account-copy"><strong>{{ account }}</strong><small>{{ roleNames(session.user?.roles) }}</small></span>
        </button>
        <template #dropdown><el-dropdown-menu><el-dropdown-item command="sync">同步账号与菜单</el-dropdown-item><el-dropdown-item command="sessions">登录设备</el-dropdown-item><el-dropdown-item command="password">修改密码</el-dropdown-item><el-dropdown-item command="switch">切换账号</el-dropdown-item><el-dropdown-item divided command="logout">退出登录</el-dropdown-item></el-dropdown-menu></template>
      </el-dropdown>
    </template>
    <template #actions><slot name="actions" /></template>
    <StateBlock v-if="!hasMenus && syncing" state="loading" title="正在读取菜单…" />
    <StateBlock v-else-if="!hasMenus" state="error" title="没有获取到可用菜单"><el-button type="primary" :loading="syncing" @click="syncMenus">重新同步菜单</el-button></StateBlock>
    <StateBlock v-else-if="nav.length === 0" state="empty" title="当前视角没有可访问的菜单"><el-button :loading="syncing" @click="syncMenus">重新同步菜单</el-button></StateBlock>
    <template v-else>
      <el-alert v-if="syncError" class="sync-alert" type="warning" show-icon :closable="false" :title="`菜单同步失败：${syncError}`" />
      <RouterView />
    </template>

    <el-dialog v-model="passwordVisible" title="修改密码" width="460px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="原密码">
          <el-input v-model="passwordForm.oldPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="passwordForm.newPassword" type="password" show-password placeholder="至少 8 位" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="passwordForm.confirmPassword" type="password" show-password />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="passwordVisible = false">取消</el-button>
        <el-button type="primary" :loading="passwordSaving" @click="submitPassword">确认修改</el-button>
      </template>
    </el-dialog>

    <SessionDialog v-model="sessionsVisible" :api="api" />
  </AppShell>
</template>

<style scoped>
.view-chip { padding: 4px 10px; border-radius: 999px; background: var(--ml-brand-soft); color: var(--ml-brand); font-size: 12px; }
.account-trigger { display: flex; align-items: center; gap: 8px; padding: 4px 8px; border: 0; border-radius: 8px; background: transparent; color: inherit; cursor: pointer; text-align: left; transition: background-color var(--ml-fast) var(--ml-ease); }
.account-trigger:hover { background: var(--ml-surface-2); }
.account-trigger:active { transform: scale(0.98); }
.avatar { display: grid; place-items: center; width: 30px; height: 30px; border-radius: 50%; background: var(--ml-brand-soft); color: var(--ml-brand); font-size: 13px; font-weight: 600; }
.account-copy { display: flex; flex-direction: column; max-width: 120px; }
.account-copy strong { overflow: hidden; font-size: 12px; font-weight: 500; text-overflow: ellipsis; white-space: nowrap; }
.account-copy small { overflow: hidden; margin-top: 1px; color: var(--ml-ink-3); font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.sync-alert { margin-bottom: 16px; }
@media (max-width: 700px) { .account-copy { display: none; } }
</style>
