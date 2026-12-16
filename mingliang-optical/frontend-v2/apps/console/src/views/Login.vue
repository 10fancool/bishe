<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AuthSplitLayout from '@ml/ui/components/AuthSplitLayout.vue'
import { appUrl, roleNames } from '@ml/shared'
import { api, signIn } from '@/session'

const route = useRoute()
const router = useRouter()
const form = ref({ username: '', password: '' })
const formRef = ref(null)
const loading = ref(false)
const denied = ref(null)
const rules = {
  username: [{ required: true, message: '请输入员工账号', trigger: ['blur', 'change'] }],
  password: [{ required: true, message: '请输入密码', trigger: ['blur', 'change'] }]
}
// 三家门店各一套岗位账号，方便演示「按门店隔离数据」：换账号即换店
const demo = [
  { u: 'manager01', d: '店长 / 订单审核 · 中华城店' },
  { u: 'opto01', d: '验光 / 加工 / 质检 · 中华城店' },
  { u: 'sales01', d: '店员 · 中华城店' },
  { u: 'manager02', d: '店长 / 订单审核 · SM广场店' },
  { u: 'opto02', d: '验光师 · SM广场店' },
  { u: 'sales02', d: '店员 · SM广场店' },
  { u: 'manager03', d: '店长 / 订单审核 · 集美万达店' },
  { u: 'opto03', d: '验光师 · 集美万达店' },
  { u: 'sales03', d: '店员 · 集美万达店' }
]
const steps = ['按当前岗位聚焦今日待办', '完成预约、验光与处方复核', '推进加工、库存和取镜核销']

async function submit() {
  try { await formRef.value?.validate() } catch { return }
  loading.value = true
  denied.value = null
  try {
    const data = await api.auth.login(form.value.username, form.value.password)
    const roles = data.roles || []
    const allowed = roles.some((r) => ['SALES', 'OPTOMETRY', 'LAB', 'QC', 'STORE_MGR', 'ORDER_AUDIT', 'HQ_OPS', 'SYS_ADMIN'].includes(r))
    if (!allowed) {
      denied.value = roles.includes('CONSUMER')
        ? { message: '顾客账号不能进入门店工作台，本次登录态未保存。', url: `${appUrl(5181)}/login`, label: '前往顾客服务中心' }
        : { message: '该账号没有门店岗位或巡店权限，请联系管理员授权。', url: '', label: '' }
      return
    }
    signIn(data)
    ElMessage.success(`${data.realName || data.username} · ${roleNames(data.roles)}`)
    router.replace(route.query.redirect || '/todo')
  } catch (e) { ElMessage.error(e.message) } finally { loading.value = false }
}
function goTarget() { if (denied.value?.url) window.location.href = denied.value.url }
</script>

<template>
  <AuthSplitLayout
    scope="console"
    eyebrow="门店工作台"
    title="验光、复核、加工，一体化作业"
    description="按门店隔离数据，按岗位聚焦菜单，让配镜流程清晰可追踪。"
    :steps="steps"
  >
    <h2 class="login-title">员工登录</h2>
    <el-alert v-if="denied" class="role-denied" type="warning" :closable="false" show-icon :title="denied.message">
      <el-button v-if="denied.url" size="small" type="primary" plain @click="goTarget">{{ denied.label }}</el-button>
    </el-alert>
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
      <el-form-item label="员工账号" prop="username"><el-input v-model="form.username" size="large" placeholder="例如 manager01" /></el-form-item>
      <el-form-item label="密码" prop="password"><el-input v-model="form.password" type="password" show-password size="large" @keyup.enter="submit" /></el-form-item>
      <el-button type="primary" size="large" class="login-submit" :loading="loading" @click="submit">进入门店工作台</el-button>
    </el-form>
    <div class="demo-accounts">
      <span class="demo-title">演示账号 · 密码 123456</span>
      <div class="demo-list">
        <button v-for="d in demo" :key="d.u" @click="form = { username: d.u, password: '123456' }; denied = null">
          <strong>{{ d.u }}</strong><span>{{ d.d }}</span>
        </button>
      </div>
    </div>
  </AuthSplitLayout>
</template>
