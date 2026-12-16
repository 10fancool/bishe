<script setup>
/**
 * 登录设备管理（三端共用）。
 *
 * 会话由后端 sys_user_session 维护：退出登录只撤销当前设备，
 * 改密/停用/调店会撤销该账号全部会话。这里只负责展示与单个撤销，
 * 真正的权限校验在后端，前端隐藏按钮不算权限。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  /** 各端传入自己的 api 对象（api.auth.sessions 等） */
  api: { type: Object, required: true }
})
const emit = defineEmits(['update:modelValue'])

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value)
})

const loading = ref(false)
const error = ref('')
const sessions = ref([])
const busyId = ref(null)
const revokingOthers = ref(false)

watch(() => props.modelValue, (open) => {
  if (open) load()
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    const data = await props.api.auth.sessions()
    sessions.value = Array.isArray(data) ? data : []
  } catch (e) {
    error.value = e?.message || '读取设备列表失败'
    sessions.value = []
  } finally {
    loading.value = false
  }
}

const othersCount = computed(() => sessions.value.filter((item) => !item.current).length)

async function revoke(item) {
  if (!item || item.current || busyId.value) return
  try {
    await ElMessageBox.confirm(
      `撤销后该设备需要重新登录，确定撤销「${item.deviceName || '未知设备'}」？`,
      '撤销设备',
      { type: 'warning', confirmButtonText: '撤销', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  busyId.value = item.id
  try {
    await props.api.auth.revokeSession(item.id)
    ElMessage.success('已撤销该设备')
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '撤销失败')
  } finally {
    busyId.value = null
  }
}

async function revokeOthers() {
  if (revokingOthers.value) return
  try {
    await ElMessageBox.confirm('当前设备保持登录，其他设备全部退出？', '退出其他设备', {
      type: 'warning',
      confirmButtonText: '退出其他设备',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  revokingOthers.value = true
  try {
    await props.api.auth.revokeOtherSessions()
    ElMessage.success('已退出其他设备')
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '操作失败')
  } finally {
    revokingOthers.value = false
  }
}

function fmt(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}
</script>

<template>
  <el-dialog v-model="visible" title="登录设备" width="620px" destroy-on-close>
    <div class="head">
      <p class="hint">同一个账号在多个设备登录时，可在这里逐一撤销。退出登录只影响当前设备。</p>
      <el-button
        v-if="othersCount > 0"
        size="small"
        :loading="revokingOthers"
        @click="revokeOthers"
      >
        退出其他设备
      </el-button>
    </div>

    <div v-if="loading" class="state">正在读取设备…</div>
    <div v-else-if="error" class="state error">
      <span>{{ error }}</span>
      <el-button size="small" @click="load">重试</el-button>
    </div>
    <div v-else-if="sessions.length === 0" class="state">暂无有效登录设备</div>
    <ul v-else class="list">
      <li v-for="item in sessions" :key="item.id" class="item" :class="{ current: item.current }">
        <div class="main">
          <div class="title">
            <strong>{{ item.deviceName || '未知设备' }}</strong>
            <span v-if="item.current" class="tag">当前设备</span>
          </div>
          <div class="meta">
            <span>IP {{ item.ip || '—' }}</span>
            <span>登录 {{ fmt(item.createTime) }}</span>
            <span>最近活动 {{ fmt(item.lastSeenTime) }}</span>
            <span>到期 {{ fmt(item.expireTime) }}</span>
          </div>
        </div>
        <el-button
          v-if="!item.current"
          size="small"
          text
          type="danger"
          :loading="busyId === item.id"
          @click="revoke(item)"
        >
          撤销
        </el-button>
      </li>
    </ul>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.head { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
.hint { margin: 0; color: var(--ml-ink-3); font-size: 12px; line-height: 1.5; }
.state { display: flex; flex-direction: column; align-items: center; gap: 10px; padding: 32px 0; color: var(--ml-ink-3); font-size: 12px; }
.state.error { color: var(--ml-danger); }
.list { display: flex; flex-direction: column; gap: 8px; max-height: 420px; margin: 0; padding: 0; overflow-y: auto; list-style: none; }
.item { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 10px 12px; border: 1px solid var(--ml-line); border-radius: 10px; background: var(--ml-surface); }
.item.current { border-color: var(--ml-brand-line); background: var(--ml-brand-soft); }
.main { min-width: 0; }
.title { display: flex; align-items: center; gap: 8px; font-size: 13px; }
.tag { padding: 1px 7px; border-radius: 999px; background: var(--ml-brand-soft); color: var(--ml-brand); font-size: 10px; }
.item.current .tag { background: var(--ml-surface); }
.meta { display: flex; flex-wrap: wrap; gap: 4px 14px; margin-top: 5px; color: var(--ml-ink-3); font-size: 11px; }
</style>
