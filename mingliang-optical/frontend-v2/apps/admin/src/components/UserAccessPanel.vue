<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText } from '@ml/shared'
import { api, session } from '@/session'

const props = defineProps({ stores: { type: Array, default: () => [] } })

const ACCESS_STATUS = {
  PENDING: { label: '待审批', type: 'warning' },
  APPROVED: { label: '已批准', type: 'success' },
  REJECTED: { label: '已拒绝', type: 'danger' },
  REVOKED: { label: '已撤销', type: 'info' },
  EXPIRED: { label: '已过期', type: 'info' }
}
const statusMeta = (code) => ACCESS_STATUS[code] || { label: code || '—', type: 'info' }
const loading = ref(false)
const failed = ref('')
const rows = ref([])
const page = ref(1)
const pageSize = 10
const total = ref(0)
const saving = ref(false)
const formRef = ref(null)
const form = reactive({
  targetId: null,
  storeId: null,
  ticketNo: '',
  reason: '',
  minutes: 30
})
const rules = {
  targetId: [{ required: true, message: '请填写验光单 ID', trigger: 'blur' }],
  storeId: [{ required: true, message: '请选择申请门店', trigger: 'change' }],
  ticketNo: [{ required: true, message: '请填写支持工单号', trigger: 'blur' }],
  reason: [{ required: true, message: '请填写访问目的', trigger: 'blur' }],
  minutes: [{ required: true, message: '请填写申请时长', trigger: 'change' }]
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const data = await api.accessRequest.mine(page.value, pageSize)
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total || rows.value.length)
  } catch (error) {
    failed.value = error?.message || '访问工单加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (saving.value || !formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await api.accessRequest.create({
      targetType: 'OPTOMETRY',
      targetId: Number(form.targetId),
      storeId: form.storeId,
      ticketNo: form.ticketNo.trim(),
      reason: form.reason.trim(),
      minutes: Number(form.minutes)
    })
    ElMessage.success('支持工单已提交，等待门店店长审批')
    form.targetId = null
    form.ticketNo = ''
    form.reason = ''
    form.minutes = 30
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '提交失败')
  } finally {
    saving.value = false
  }
}

async function revoke(row) {
  try {
    await ElMessageBox.confirm(
      `确认撤销访问工单 #${row.id}？已派发的临时授权会立即失效。`,
      '撤销访问工单',
      { type: 'warning', confirmButtonText: '确认撤销' }
    )
  } catch {
    return
  }
  try {
    await api.accessRequest.revoke(row.id)
    ElMessage.success('访问工单已撤销')
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '撤销失败')
  }
}

onMounted(() => {
  form.storeId = session.user?.storeId || props.stores[0]?.id || null
  load()
})
</script>

<template>
  <div class="admin-panel access-panel">
    <div class="access-head">
      <div>
        <h3>提交支持工单</h3>
        <p class="admin-muted">仅支持申请查看指定验光单；提交后由门店店长审批，批准后授权在申请时长内有效。</p>
      </div>
    </div>
    <el-form ref="formRef" :model="form" :rules="rules" label-width="96px" class="access-form">
      <div class="access-grid">
        <el-form-item label="验光单 ID" prop="targetId">
          <el-input-number v-model="form.targetId" :min="1" :controls="false" placeholder="处方详情中的记录 ID" style="width: 100%" />
        </el-form-item>
        <el-form-item label="申请门店" prop="storeId">
          <el-select v-model="form.storeId" placeholder="选择门店" style="width: 100%">
            <el-option v-for="store in props.stores" :key="store.id" :label="store.name" :value="store.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="支持工单号" prop="ticketNo">
          <el-input v-model="form.ticketNo" maxlength="64" placeholder="例如：TK-20261207-001" />
        </el-form-item>
        <el-form-item label="申请时长" prop="minutes">
          <el-input-number v-model="form.minutes" :min="5" :max="60" :step="5" style="width: 140px" />
          <span class="admin-muted" style="margin-left: 8px">分钟</span>
        </el-form-item>
        <el-form-item label="访问目的" prop="reason" class="full">
          <el-input v-model="form.reason" type="textarea" :rows="2" maxlength="300" show-word-limit
            placeholder="说明为何需要查看该验光单，例如：顾客投诉镜片不适，需核对原始处方" />
        </el-form-item>
      </div>
      <el-form-item>
        <el-button type="primary" :loading="saving" @click="submit">提交支持工单</el-button>
      </el-form-item>
    </el-form>
  </div>

  <div class="admin-panel">
    <div class="access-head">
      <h3>我的访问工单</h3>
      <el-button size="small" :loading="loading" @click="load">刷新</el-button>
    </div>
    <StateBlock v-if="loading" state="loading" />
    <StateBlock v-else-if="failed" state="error" :desc="failed">
      <el-button size="small" @click="load">重试</el-button>
    </StateBlock>
    <StateBlock v-else-if="rows.length === 0" title="暂无访问工单" desc="提交支持工单后可在此跟踪审批进度" />
    <el-table v-else :data="rows" row-key="id" size="small">
      <el-table-column prop="id" label="申请号" width="80" />
      <el-table-column label="验光单" width="100">
        <template #default="{ row }"><span class="ml-num">#{{ row.targetId }}</span></template>
      </el-table-column>
      <el-table-column prop="ticketNo" label="支持工单" min-width="130" />
      <el-table-column prop="reason" label="访问目的" min-width="200" show-overflow-tooltip />
      <el-table-column label="时长" width="90">
        <template #default="{ row }"><span class="ml-num">{{ row.requestedMinutes }}</span> 分钟</template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="statusMeta(row.status).type">{{ statusMeta(row.status).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="审批信息" min-width="170">
        <template #default="{ row }">
          <div v-if="row.approverName">
            {{ row.approverName }}
            <span class="admin-sub"> · {{ dateTimeText(row.approveTime) }}</span>
          </div>
          <div v-if="row.approveComment" class="admin-sub">{{ row.approveComment }}</div>
          <span v-if="!row.approverName && !row.approveComment" class="admin-muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="有效至" width="140">
        <template #default="{ row }">
          <span class="ml-num">{{ row.expireAt ? dateTimeText(row.expireAt) : '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="提交时间" width="140">
        <template #default="{ row }"><span class="ml-num">{{ dateTimeText(row.createTime) }}</span></template>
      </el-table-column>
      <el-table-column label="操作" width="90">
        <template #default="{ row }">
          <el-button v-if="['PENDING', 'APPROVED'].includes(row.status)" link type="danger" size="small" @click="revoke(row)">
            撤销
          </el-button>
          <span v-else class="admin-muted">—</span>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination layout="prev, pager, next, total" size="small" :page-size="pageSize"
        :current-page="page" :total="total" :disabled="loading"
        @current-change="(p) => { page = p; load() }" />
    </div>
  </div>
</template>

<style scoped>
.access-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 16px;
  border-bottom: 1px solid var(--ml-line);
}
.access-head h3 { margin: 0 0 4px; font-size: 15px; font-weight: 500; }
.access-head p { margin: 0; font-size: 12px; color: var(--ml-ink-3); line-height: 1.5; }
.access-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
  padding: 14px 16px 0;
}
.access-grid .full { grid-column: 1 / -1; }
.access-form { padding-bottom: 8px; }
.pager { display: flex; justify-content: flex-end; padding: var(--ml-gap-3) var(--ml-gap-4); }
</style>
