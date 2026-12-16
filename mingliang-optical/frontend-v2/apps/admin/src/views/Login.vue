<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AuthSplitLayout from '@ml/ui/components/AuthSplitLayout.vue'
import { appUrl } from '@ml/shared'
import { api, signIn } from '@/session'

const route = useRoute()
const router = useRouter()
const form = ref({ username: '', password: '' })
const formRef = ref(null)
const loading = ref(false)
const denied = ref(null)
const rules = {
  username: [{ required: true, message: '请输入管理员账号', trigger: ['blur', 'change'] }],
  password: [{ required: true, message: '请输入密码', trigger: ['blur', 'change'] }]
}
const demo = [
  { u: 'hq01', d: '总部运营' },
  { u: 'admin', d: '系统管理员' },
  { u: 'hqAdmin01', d: '总部 + 系统双角色' }
]
const steps = ['总部运营：门店、人员、销售与积分', '平台治理：角色、菜单、接口与数据权限', '双角色：顶栏切换运营与平台视角']

async function submit() {
  try { await formRef.value?.validate() } catch { return }
  loading.value = true
  denied.value = null
  try {
    const data = await api.auth.login(form.value.username, form.value.password)
    const roles = data.roles || []
    if (!roles.some((r) => ['HQ_OPS', 'SYS_ADMIN'].includes(r))) {
      denied.value = {
        message: roles.some((r) => ['SALES', 'OPTOMETRY', 'LAB', 'QC', 'STORE_MGR', 'ORDER_AUDIT'].includes(r))
          ? '门店岗位请使用门店工作台，本次登录态未保存。'
          : '顾客账号请使用顾客服务中心，本次登录态未保存。',
        url: roles.some((r) => ['SALES', 'OPTOMETRY', 'LAB', 'QC', 'STORE_MGR', 'ORDER_AUDIT'].includes(r))
          ? `${appUrl(5182)}/login` : `${appUrl(5181)}/login`,
        label: roles.includes('CONSUMER') && roles.length === 1 ? '前往顾客服务中心' : '前往门店工作台'
      }
      return
    }
    signIn(data)
    ElMessage.success(`欢迎，${data.realName || data.username}`)
    router.replace(route.query.redirect || '/home')
  } catch (e) { ElMessage.error(e.message) } finally { loading.value = false }
}
function goTarget() { if (denied.value?.url) window.location.href = denied.value.url }
</script>

<template>
  <AuthSplitLayout
    scope="admin"
    eyebrow="总部管理端"
    title="连锁运营与平台治理，各有边界"
    description="总部账号按职责划分工作台，双角色用户可随时切换视角。"
    :steps="steps"
  >
    <h2 class="login-title">管理员登录</h2>
    <p class="login-subtitle">仅限总部运营与系统管理账号</p>
    <el-alert v-if="denied" class="role-denied" type="warning" :closable="false" show-icon :title="denied.message">
      <el-button v-if="denied.url" size="small" type="primary" plain @click="goTarget">{{ denied.label }}</el-button>
    </el-alert>
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
      <el-form-item label="管理员账号" prop="username"><el-input v-model="form.username" size="large" placeholder="例如 hq01" /></el-form-item>
      <el-form-item label="密码" prop="password"><el-input v-model="form.password" type="password" show-password size="large" @keyup.enter="submit" /></el-form-item>
      <el-button type="primary" size="large" class="login-submit" :loading="loading" @click="submit">进入总部管理端</el-button>
    </el-form>
    <div class="demo-accounts">
      <span class="demo-title">演示账号 · 密码 123456</span>
      <div class="demo-list">
        <button v-for="d in demo" :key="d.u" @click="form = { username: d.u, password: '123456' }; denied = null"><strong>{{ d.u }}</strong><span>{{ d.d }}</span></button>
      </div>
    </div>
  </AuthSplitLayout>
</template>
