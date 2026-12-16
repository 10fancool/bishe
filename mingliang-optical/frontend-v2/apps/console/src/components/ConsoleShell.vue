<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppShell from '@ml/ui/components/AppShell.vue'
import SessionDialog from '@ml/ui/components/SessionDialog.vue'
import { dateTimeText } from '@ml/shared'
import { api, roleLabel, session, signOut } from '@/session'
import { visibleNav } from '@/nav'

const props = defineProps({
  title: String,
  subtitle: String,
  nav: { type: Array, default: () => null }
})
const router = useRouter()
const storeName = ref('')
const navItems = computed(() => props.nav || visibleNav(session.user?.menus))
const accountName = computed(() => session.user?.realName || session.user?.username || '')
const accountStore = computed(() => session.user?.storeId ? (storeName.value || `门店 ${session.user.storeId}`) : '总部')
const accountSummary = computed(() => [accountName.value, session.user?.username !== accountName.value && session.user?.username,
  roleLabel.value, accountStore.value].filter(Boolean).join(' · '))

const staffUnread = ref(0)
const staffLoading = ref(false)
const staffMessages = ref([])
let staffTimer = null

async function refreshStaffUnread() {
  try {
    staffUnread.value = Number(await api.notify.staffUnread()) || 0
  } catch {
    staffUnread.value = 0
  }
}

async function loadStaffMessages() {
  staffLoading.value = true
  try {
    const data = await api.notify.staffList(1, 10)
    staffMessages.value = data?.list || []
  } catch {
    staffMessages.value = []
  } finally {
    staffLoading.value = false
  }
  refreshStaffUnread()
}

async function markStaffRead(message) {
  if (!message || message.readFlag) return
  try {
    await api.notify.staffReadOne(message.id)
    message.readFlag = 1
    staffUnread.value = Math.max(0, staffUnread.value - 1)
  } catch {
    // 失败时保留未读状态，下次打开再试
  }
}

async function markAllStaffRead() {
  try {
    await api.notify.staffReadAll()
    staffMessages.value.forEach((item) => { item.readFlag = 1 })
    staffUnread.value = 0
  } catch {
    // 保留原状态
  }
}

function handleUserCommand(command) {
  if (command === 'password') {
    openPassword()
    return
  }
  if (command === 'sessions') {
    sessionsVisible.value = true
    return
  }
  if (command === 'logout' || command === 'switch') {
    signOut()
    router.replace('/login')
  }
}

const sessionsVisible = ref(false)

const passwordVisible = ref(false)
const passwordSaving = ref(false)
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
    signOut()
    router.replace('/login')
  } catch (error) {
    ElMessage.error(error?.message || '修改密码失败')
  } finally {
    passwordSaving.value = false
  }
}
onMounted(async () => {
  refreshStaffUnread()
  staffTimer = setInterval(refreshStaffUnread, 60000)
  if (!session.user?.storeId) return
  try {
    const stores = await api.store.list()
    storeName.value = stores.find((s) => s.id === session.user.storeId)?.name || `门店 ${session.user.storeId}`
  } catch { storeName.value = `门店 ${session.user.storeId}` }
})

onUnmounted(() => {
  if (staffTimer) {
    clearInterval(staffTimer)
    staffTimer = null
  }
})
</script>

<template>
  <AppShell :title="title" :subtitle="subtitle" :nav="navItems" brand="门店工作台" scope="console">
    <template #top-actions>
      <el-popover
        placement="bottom-end"
        :width="380"
        trigger="click"
        popper-class="staff-notify-pop"
        @show="loadStaffMessages"
      >
        <template #reference>
          <el-badge :value="staffUnread" :max="99" :hidden="staffUnread === 0" class="staff-badge">
            <el-button size="small" text class="staff-trigger">通知</el-button>
          </el-badge>
        </template>
        <div class="staff-head">
          <strong>员工通知</strong>
          <el-button v-if="staffUnread > 0" link type="primary" size="small" @click="markAllStaffRead">
            全部已读
          </el-button>
        </div>
        <div v-if="staffLoading" class="staff-state">正在读取通知…</div>
        <div v-else-if="staffMessages.length === 0" class="staff-state">暂无员工通知</div>
        <div v-else class="staff-list">
          <button
            v-for="message in staffMessages"
            :key="message.id"
            type="button"
            class="staff-item"
            :class="{ unread: !message.readFlag }"
            @click="markStaffRead(message)"
          >
            <span class="staff-title">{{ message.title }}</span>
            <span class="staff-content">{{ message.content }}</span>
            <span class="staff-time">{{ dateTimeText(message.createTime) }}</span>
          </button>
        </div>
      </el-popover>
      <el-dropdown trigger="click" @command="handleUserCommand">
        <button type="button" class="account-trigger" :title="accountSummary" :aria-label="`当前登录 ${accountSummary}，账号菜单`">
          <span class="account-avatar" aria-hidden="true">{{ accountName.slice(0, 1) }}</span>
          <span class="account-copy">
            <strong>{{ accountName }} <small>{{ accountStore }}</small></strong>
            <span>{{ roleLabel }}</span>
          </span>
        </button>
        <template #dropdown><el-dropdown-menu><el-dropdown-item command="sessions">登录设备</el-dropdown-item><el-dropdown-item command="password">修改密码</el-dropdown-item><el-dropdown-item command="switch">切换账号</el-dropdown-item><el-dropdown-item divided command="logout">退出登录</el-dropdown-item></el-dropdown-menu></template>
      </el-dropdown>
    </template>
    <template #actions><slot name="actions" /></template>
    <slot />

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
.account-trigger { display: flex; align-items: center; gap: 8px; padding: 0; border: 0; background: transparent; color: inherit; cursor: pointer; text-align: left; transition: transform var(--ml-fast) var(--ml-ease); }
.account-trigger:hover .account-avatar { background: var(--ml-brand-line); }
.account-trigger:active { transform: scale(0.985); }
.account-avatar { display: grid; place-items: center; width: 30px; height: 30px; border-radius: 50%; background: var(--ml-brand-soft); color: var(--ml-brand); font-size: 13px; font-weight: 600; }
.account-copy { display: flex; flex-direction: column; max-width: 250px; }
.account-copy strong, .account-copy > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.account-copy strong { font-size: 13px; font-weight: 600; }
.account-copy small { margin-inline-start: 4px; color: var(--ml-ink-2); font-size: 11px; font-weight: 400; }
.account-copy > span { margin-top: 2px; color: var(--ml-ink-2); font-size: 11px; }
.staff-trigger { color: var(--ml-ink-2); }
.staff-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; }
.staff-state { padding: 18px 4px; color: var(--ml-ink-3); font-size: 12px; text-align: center; }
.staff-list { display: flex; flex-direction: column; gap: 6px; max-height: 360px; overflow-y: auto; }
.staff-item { display: flex; flex-direction: column; gap: 3px; width: 100%; padding: 9px 10px; border: 1px solid var(--ml-line); border-radius: 8px; background: var(--ml-surface); color: inherit; text-align: left; cursor: pointer; }
.staff-item:hover { background: var(--ml-surface-2); }
.staff-item.unread { border-color: var(--ml-brand-line); background: var(--ml-brand-soft); }
.staff-title { font-size: 12px; font-weight: 600; }
.staff-content { color: var(--ml-ink-2); font-size: 12px; line-height: 1.5; }
.staff-time { color: var(--ml-ink-3); font-size: 10px; }
@media (max-width: 640px) { .account-copy { max-width: 200px; } }
</style>
