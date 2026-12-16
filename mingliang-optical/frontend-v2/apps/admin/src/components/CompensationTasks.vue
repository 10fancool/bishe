<script setup>
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { dateTimeText } from '@ml/shared'
import { api, hasAdminRole } from '@/session'

const visible = ref(false)
const busy = ref(false)
const failed = ref('')
const tasks = ref([])
const more = ref(false)
const stateName = task => task.status === 'MANUAL' ? '待人工处理' : '等待执行'

async function load(append = false) {
  if (busy.value || !hasAdminRole()) return
  busy.value = true
  failed.value = ''
  try {
    const rows = await api.report.compensations(append ? tasks.value.at(-1)?.id : 0)
    tasks.value = append ? tasks.value.concat(rows) : rows
    more.value = rows.length === 100
  } catch (e) { failed.value = e.message }
  finally { busy.value = false }
}
async function retry(task) {
  if (busy.value || !hasAdminRole() || task.status !== 'MANUAL') return
  busy.value = true
  try {
    await ElMessageBox.confirm(
      ['订单 ' + task.orderNo, '任务 ' + task.taskType, '当前状态 ' + stateName(task) + '（MANUAL）',
        '请确认已排查失败原因。重新排队后仍需核对订单最终状态。'].join(' · '),
      '确认人工重试', { type: 'warning', confirmButtonText: '重新排队', cancelButtonText: '取消' })
  } catch { busy.value = false; return }
  try {
    await api.report.retry(task.id)
    ElMessage.success('已重新排队，请稍后核对订单')
  } catch (e) { ElMessage.error(e.message) }
  finally { busy.value = false }
  await load()
}
</script>

<template>
  <div v-if="hasAdminRole()" class="tasks">
    <el-button @click="visible = true; load()">补偿任务</el-button>
    <el-drawer v-model="visible" title="未完成补偿任务" size="min(850px, 100vw)" append-to-body>
      <el-button :loading="busy" @click="load()">刷新列表</el-button>
      <p>仅待人工处理的任务可重试。重新排队后，请到订单详情核对处理结果。</p>
      <el-alert v-if="failed" type="error" :closable="false" :title="failed" />
      <el-table v-else :data="tasks" v-loading="busy" empty-text="暂无未完成任务">
        <el-table-column prop="orderNo" label="订单号" min-width="185" />
        <el-table-column prop="taskType" label="任务类型" min-width="130" />
        <el-table-column label="状态" width="110"><template #default="{ row }">{{ stateName(row) }}</template></el-table-column>
        <el-table-column prop="retryCount" label="重试次数" width="90" />
        <el-table-column label="最近更新" width="158"><template #default="{ row }">{{ dateTimeText(row.updateTime) }}</template></el-table-column>
        <el-table-column label="操作" width="100" fixed="right"><template #default="{ row }">
          <el-button v-if="row.status === 'MANUAL'" link type="primary" :disabled="busy" @click="retry(row)">人工重试</el-button>
          <span v-else>等待执行</span>
        </template></el-table-column>
      </el-table>
      <el-button v-if="more && !failed" :disabled="busy" @click="load(true)">加载更多</el-button>
    </el-drawer>
  </div>
</template>

<style scoped>
.tasks { margin: 0 0 12px; text-align: right; }
</style>
