<script setup>
/**
 * 顾客通知偏好：营销通知、预约提醒。
 * 交易/取镜/调修/安全等必要通知不受这里控制，由后端按类型放行，
 * 页面文案要写清楚，避免顾客误以为关掉后就收不到订单消息。
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { api, session, signOut } from '@/session'

const memberId = computed(() => session.user?.memberId || null)
const router = useRouter()
const loading = ref(true)
const failed = ref('')
const saving = ref(false)
const form = ref({ marketingEnabled: false, appointmentReminderEnabled: true })

const passwordSaving = ref(false)
const passwordForm = ref({ oldPassword: '', newPassword: '', confirmPassword: '' })

async function load() {
  if (!memberId.value) {
    loading.value = false
    return
  }
  loading.value = true
  failed.value = ''
  try {
    const data = await api.notify.preferences(memberId.value)
    form.value = {
      marketingEnabled: Boolean(data?.marketingEnabled),
      appointmentReminderEnabled: data?.appointmentReminderEnabled !== false
    }
  } catch (error) {
    failed.value = error?.message || '通知偏好加载失败'
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!memberId.value || saving.value) return
  saving.value = true
  try {
    await api.notify.savePreferences(memberId.value, {
      marketingEnabled: form.value.marketingEnabled,
      appointmentReminderEnabled: form.value.appointmentReminderEnabled
    })
    ElMessage.success('通知偏好已保存')
  } catch (error) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)

async function changePassword() {
  if (passwordSaving.value) return
  const formValue = passwordForm.value
  if (!formValue.oldPassword || !formValue.newPassword) {
    ElMessage.warning('请填写原密码和新密码')
    return
  }
  if (formValue.newPassword.length < 8) {
    ElMessage.warning('新密码至少 8 位')
    return
  }
  if (formValue.newPassword !== formValue.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  passwordSaving.value = true
  try {
    await api.auth.changePassword(formValue.oldPassword, formValue.newPassword)
    ElMessage.success('密码已修改，请重新登录')
    signOut()
    router.replace('/login')
  } catch (error) {
    ElMessage.error(error?.message || '修改密码失败')
  } finally {
    passwordSaving.value = false
  }
}
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />
    <div class="wrap">
      <h1>通知偏好</h1>

      <StateBlock
        v-if="!memberId"
        state="empty"
        title="当前账号未绑定会员档案"
        desc="请使用顾客账号登录后设置通知偏好"
      >
        <RouterLink to="/login"><el-button size="small">去登录</el-button></RouterLink>
      </StateBlock>

      <StateBlock v-else-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <section v-else class="panel">
        <div class="panel-head">
          <h2>消息设置</h2>
          <span class="meta">随时可以修改</span>
        </div>

        <div class="row">
          <div class="row-main">
            <strong>预约提醒</strong>
            <span class="meta">预约成功、临近到店和改期结果提醒。</span>
          </div>
          <el-switch v-model="form.appointmentReminderEnabled" />
        </div>

        <div class="row">
          <div class="row-main">
            <strong>营销通知</strong>
            <span class="meta">优惠券活动、门店上新等推荐信息，默认关闭。</span>
          </div>
          <el-switch v-model="form.marketingEnabled" />
        </div>

        <p class="tip">
          订单支付、加工进度、取镜、镜架调修、账号安全等必要通知不受以上开关影响。
        </p>

        <div class="actions">
          <el-button type="primary" :loading="saving" @click="save">保存设置</el-button>
        </div>
      </section>

      <section v-if="memberId" class="panel password-panel">
        <div class="panel-head">
          <h2>账号安全</h2>
          <span class="meta">修改后需要重新登录</span>
        </div>
        <el-form label-width="96px">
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
        <div class="actions">
          <el-button type="primary" :loading="passwordSaving" @click="changePassword">修改密码</el-button>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.wrap {
  max-width: 760px;
  margin: 0 auto;
  padding: var(--ml-gap-5);
}

h1 {
  margin: 0 0 var(--ml-gap-5);
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.panel {
  padding: var(--ml-gap-4);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
}

.password-panel {
  margin-top: var(--ml-gap-4);
}

.panel-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ml-gap-3);
  margin-bottom: var(--ml-gap-3);
}

.panel-head h2 {
  margin: 0;
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  padding: var(--ml-gap-4) 0;
  border-bottom: 1px solid var(--ml-line);
}

.row-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.row-main strong {
  font-size: var(--ml-fs-sm);
  font-weight: 500;
}

.meta {
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
}

.tip {
  margin: var(--ml-gap-4) 0 0;
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
  line-height: 1.8;
}

.actions {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--ml-gap-4);
}
</style>
