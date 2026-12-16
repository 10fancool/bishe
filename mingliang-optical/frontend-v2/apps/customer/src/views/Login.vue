<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AuthSplitLayout from '@ml/ui/components/AuthSplitLayout.vue'
import { appUrl } from '@ml/shared'
import { api, signIn } from '@/session'

const route = useRoute()
const router = useRouter()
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
    { min: 8, message: '密码至少 8 位', trigger: 'blur' }
  ]
}
const steps = ['在线选择门店与验光时段', '查看本人验光报告与屈光趋势', '跟踪配镜加工与到店取镜进度']

function rejectEmployee(data) {
  const roles = data?.roles || []
  const staff = roles.some((role) => role !== 'CONSUMER')
  if (!staff && roles.includes('CONSUMER') && data?.memberId) return false
  const adminOnly = roles.length && roles.every((role) => ['HQ_OPS', 'SYS_ADMIN'].includes(role))
  denied.value = {
    message: staff ? '检测到员工账号，顾客端不会保存本次登录态。请前往对应工作台。' : '该账号尚未绑定会员档案，无法使用顾客服务。',
    target: staff ? (adminOnly ? `${appUrl(5183)}/login` : `${appUrl(5182)}/login`) : '',
    targetLabel: adminOnly ? '前往总部管理端' : '前往门店工作台'
  }
  return true
}

async function doLogin() {
  try { await loginFormRef.value?.validate() } catch { return }
  loading.value = true
  denied.value = null
  try {
    const data = await api.auth.login(loginForm.username, loginForm.password)
    if (rejectEmployee(data)) return
    signIn(data)
    ElMessage.success(`欢迎回来，${data.realName || data.username}`)
    router.replace(route.query.redirect || '/home')
  } catch (e) {
    ElMessage.error(e.message)
  } finally { loading.value = false }
}

async function doRegister() {
  try { await regFormRef.value?.validate() } catch { return }
  loading.value = true
  try {
    const data = await api.auth.register(regForm.phone, regForm.password, regForm.name)
    signIn(data)
    ElMessage.success('注册成功，已为你登录')
    router.replace(route.query.redirect || '/home')
  } catch (e) { ElMessage.error(e.message) } finally { loading.value = false }
}

function fillDemo() {
  Object.assign(loginForm, { username: 'customer01', password: '123456' })
  denied.value = null
}
function goTarget() { if (denied.value?.target) window.location.href = denied.value.target }
</script>

<template>
  <AuthSplitLayout
    scope="customer"
    eyebrow="顾客服务中心"
    title="清晰视界，从认真验光开始"
    description="预约、验光、选镜、加工与取镜，一站查看完整配镜旅程。"
    :steps="steps"
  >
    <h2 class="login-title">{{ tab === 'login' ? '欢迎回来' : '注册会员' }}</h2>
    <p class="login-subtitle">登录后仅可查看本人档案、订单与验光报告</p>
    <el-tabs v-model="tab" class="login-tabs">
      <el-tab-pane label="账号登录" name="login" />
      <el-tab-pane label="新会员注册" name="register" />
    </el-tabs>
    <el-alert v-if="denied" class="role-denied" type="warning" :closable="false" show-icon :title="denied.message">
      <el-button v-if="denied.target" size="small" type="primary" plain @click="goTarget">
        {{ denied.targetLabel }}
      </el-button>
    </el-alert>
    <el-form v-if="tab === 'login'" ref="loginFormRef" :model="loginForm" :rules="loginRules" label-position="top" @submit.prevent="doLogin">
      <el-form-item label="手机号 / 账号" prop="username">
        <el-input v-model="loginForm.username" size="large" placeholder="customer01 或注册手机号" />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input v-model="loginForm.password" type="password" show-password size="large" @keyup.enter="doLogin" />
      </el-form-item>
      <el-button type="primary" size="large" class="login-submit" :loading="loading" @click="doLogin">登录</el-button>
    </el-form>
    <el-form v-else ref="regFormRef" :model="regForm" :rules="regRules" label-position="top" @submit.prevent="doRegister">
      <el-form-item label="手机号" prop="phone"><el-input v-model="regForm.phone" size="large" placeholder="11 位手机号" /></el-form-item>
      <el-form-item label="密码" prop="password"><el-input v-model="regForm.password" type="password" show-password size="large" placeholder="至少 8 位" /></el-form-item>
      <el-form-item label="称呼（可选）" prop="name"><el-input v-model="regForm.name" size="large" placeholder="例如：张女士" /></el-form-item>
      <el-button type="primary" size="large" class="login-submit" :loading="loading" @click="doRegister">注册</el-button>
    </el-form>
    <div v-if="tab === 'login'" class="demo-accounts">
      <span class="demo-title">演示账号 · 密码 123456</span>
      <div class="demo-list"><button @click="fillDemo"><strong>customer01</strong><span>顾客 · 完整配镜流程</span></button></div>
    </div>
  </AuthSplitLayout>
</template>

<style scoped>
.login-tabs { margin-bottom: 18px; }
:deep(.el-form-item) { margin-bottom: 16px; }
:deep(.el-tabs__nav-wrap::after) { height: 1px; }
</style>
