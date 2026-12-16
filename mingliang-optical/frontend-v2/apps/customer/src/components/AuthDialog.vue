<script setup>
import { ref, reactive } from 'vue'
import { ElMessage } from 'element-plus'
import { appUrl } from '@ml/shared'
import { api, signIn, hasCustomerRole } from '@/session'

/**
 * 登录弹层。
 * 游客点「预约」「下单」时用它就地登录，不跳页、不丢失当前上下文——
 * 旧版没有这条路径，游客只能被踢回登录页，回来时选好的门店和镜架全没了。
 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  title: { type: String, default: '登录后继续' },
  hint: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue', 'success'])

const tab = ref('login')
const loading = ref(false)
const denied = ref(null)
const loginForm = reactive({ username: '', password: '' })
const regForm = reactive({ phone: '', password: '', name: '' })

const loginFormRef = ref(null)
const regFormRef = ref(null)

const loginRules = {
  username: [{ required: true, message: '请输入手机号或账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const regRules = {
  phone: [
    { required: true, message: '请输入手机号', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '请输入正确的 11 位手机号', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' }
  ]
}

function close() {
  emit('update:modelValue', false)
}
function goTarget() { if (denied.value?.url) window.location.href = denied.value.url }

async function doLogin() {
  if (!loginFormRef.value) return
  try {
    await loginFormRef.value.validate()
  } catch {
    return
  }
  loading.value = true
  try {
    const data = await api.auth.login(loginForm.username, loginForm.password)
    if (!hasCustomerRole(data)) {
      const roles = data.roles || []
      const adminOnly = roles.length && roles.every((r) => ['HQ_OPS', 'SYS_ADMIN'].includes(r))
      denied.value = {
        url: adminOnly ? `${appUrl(5183)}/login` : `${appUrl(5182)}/login`,
        label: adminOnly ? '前往总部管理端' : '前往门店工作台'
      }
      return
    }
    denied.value = null
    signIn(data)
    ElMessage.success('已登录')
    close()
    emit('success', data)
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function doRegister() {
  if (!regFormRef.value) return
  try {
    await regFormRef.value.validate()
  } catch {
    return
  }
  loading.value = true
  try {
    const data = await api.auth.register(regForm.phone, regForm.password, regForm.name)
    signIn(data)
    ElMessage.success('注册成功，已为你登录')
    close()
    emit('success', data)
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="400"
    align-center
    @update:model-value="close"
  >
    <p v-if="hint" class="hint">{{ hint }}</p>
    <el-alert v-if="denied" type="warning" :closable="false" show-icon title="员工或管理员账号不能在顾客端登录，本次登录态未保存。">
      <el-button size="small" type="primary" plain @click="goTarget">{{ denied.label }}</el-button>
    </el-alert>

    <div class="tabs">
      <button :class="{ on: tab === 'login' }" @click="tab = 'login'">登录</button>
      <button :class="{ on: tab === 'register' }" @click="tab = 'register'">注册</button>
    </div>

    <el-form
      v-if="tab === 'login'"
      ref="loginFormRef"
      :model="loginForm"
      :rules="loginRules"
      label-position="top"
      @submit.prevent="doLogin"
    >
      <el-form-item prop="username">
        <template #label><span class="field-label">手机号 / 账号</span></template>
        <el-input v-model="loginForm.username" size="large" placeholder="注册手机号，或演示账号 customer01" />
      </el-form-item>
      <el-form-item prop="password">
        <template #label><span class="field-label">密码</span></template>
        <el-input
          v-model="loginForm.password"
          type="password"
          show-password
          size="large"
          @keyup.enter="doLogin"
        />
      </el-form-item>
      <el-button type="primary" size="large" class="submit" :loading="loading" @click="doLogin">
        登录并继续
      </el-button>
    </el-form>

    <el-form
      v-else
      ref="regFormRef"
      :model="regForm"
      :rules="regRules"
      label-position="top"
      @submit.prevent="doRegister"
    >
      <el-form-item prop="phone">
        <template #label><span class="field-label">手机号</span></template>
        <el-input v-model="regForm.phone" size="large" placeholder="11 位手机号" />
      </el-form-item>
      <el-form-item prop="password">
        <template #label><span class="field-label">密码</span></template>
        <el-input
          v-model="regForm.password"
          type="password"
          show-password
          size="large"
          placeholder="至少 6 位"
        />
      </el-form-item>
      <el-form-item prop="name">
        <template #label><span class="field-label">称呼（可选）</span></template>
        <el-input v-model="regForm.name" size="large" placeholder="例如：张女士" />
      </el-form-item>
      <el-button type="primary" size="large" class="submit" :loading="loading" @click="doRegister">
        注册并继续
      </el-button>
    </el-form>

    <p class="tip">演示账号：customer01 / 123456</p>
  </el-dialog>
</template>

<style scoped>
.hint {
  margin: 0 0 14px;
  padding: 10px 12px;
  border-radius: var(--ml-radius);
  background: var(--ml-brand-soft);
  color: var(--ml-brand);
  font-size: var(--ml-fs-sm);
  line-height: 1.6;
}

.tabs {
  display: flex;
  gap: 6px;
  background: var(--ml-surface-2);
  padding: 4px;
  border-radius: var(--ml-radius-pill);
  margin-bottom: var(--ml-gap-3);
}

.tabs button {
  flex: 1;
  border: none;
  background: transparent;
  padding: 7px 0;
  border-radius: var(--ml-radius-pill);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
  cursor: pointer;
  transition: background-color var(--ml-fast) var(--ml-ease),
    color var(--ml-fast) var(--ml-ease),
    box-shadow var(--ml-fast) var(--ml-ease);
}

.tabs button.on {
  background: var(--ml-surface);
  color: var(--ml-ink);
  font-weight: 500;
  box-shadow: var(--ml-shadow-1);
}

.field-label {
  display: block;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

:deep(.el-form-item) {
  margin-bottom: var(--ml-gap-3);
}

:deep(.el-form-item__label) {
  padding: 0 0 6px;
  line-height: 1.5;
  justify-content: flex-start;
}

:deep(.el-form-item__error) {
  padding-top: 3px;
}

.submit {
  width: 100%;
  margin-top: var(--ml-gap-4);
}

.tip {
  margin: var(--ml-gap-3) 0 0;
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
  text-align: center;
}
</style>
