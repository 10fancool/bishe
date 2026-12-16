<script setup>
/**
 * 敏感访问审批（店长）。
 *
 * 总部管理员提交支持工单后，由验光单所属门店的店长审批：
 * 批准后系统派发限时 RX_VIEW_SENSITIVE 单据授权，到期自动失效；
 * 店长在处理前应先核对工单号、访问目的与申请时长。
 */
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ConsoleShell from '@/components/ConsoleShell.vue'
import { dateTimeText } from '@ml/shared'
import { api } from '@/session'

const STATUS_META = {
  PENDING: { label: '待审批', type: 'warning' },
  APPROVED: { label: '已批准', type: 'success' },
  REJECTED: { label: '已拒绝', type: 'danger' },
  REVOKED: { label: '已撤销', type: 'info' },
  EXPIRED: { label: '已过期', type: 'info' }
}

const loading = ref(false)
const failed = ref('')
const rows = ref([])
const statusFilter = ref('')
const page = ref(1)
const PAGE_SIZE = 20
const total = ref(0)

const actionVisible = ref(false)
const actionSaving = ref(false)
const actionMode = ref('approve')
const actionTarget = ref(null)
const actionComment = ref('')

const filteredRows = computed(() =>
  statusFilter.value ? rows.value.filter((row) => row.status === statusFilter.value) : rows.value
)

const pendingCount = computed(() => rows.value.filter((row) => row.status === 'PENDING').length)

const statusMeta = (code) => STATUS_META[code] || { label: code || '—', type: 'info' }

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const data = await api.accessRequest.manager(page.value, PAGE_SIZE)
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total || rows.value.length)
  } catch (error) {
    failed.value = error?.message || '访问申请加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function openAction(row, mode) {
  actionTarget.value = row
  actionMode.value = mode
  actionComment.value = ''
  actionVisible.value = true
}

async function submitAction() {
  if (actionSaving.value) return
  const target = actionTarget.value
  if (!target) return
  if (actionMode.value === 'reject' && !actionComment.value.trim()) {
    ElMessage.warning('拒绝申请时请填写原因')
    return
  }
  actionSaving.value = true
  try {
    if (actionMode.value === 'approve') {
      await api.accessRequest.approve(target.id, actionComment.value.trim() || undefined)
      ElMessage.success(`已批准访问申请 #${target.id}，授权 ${target.requestedMinutes} 分钟内有效`)
    } else {
      await api.accessRequest.reject(target.id, actionComment.value.trim())
      ElMessage.success(`已拒绝访问申请 #${target.id}`)
    }
    actionVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  } finally {
    actionSaving.value = false
  }
}

async function revoke(row) {
  try {
    await ElMessageBox.confirm(
      `确认撤销访问申请 #${row.id} 的授权？被授权人会立即失去该验光单的查看权限。`,
      '撤销授权',
      { type: 'warning', confirmButtonText: '确认撤销' }
    )
  } catch {
    return
  }
  try {
    await api.accessRequest.revoke(row.id)
    ElMessage.success('授权已撤销')
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '撤销失败')
  }
}

onMounted(load)
</script>

<template>
  <ConsoleShell title="敏感访问审批">
    <template #actions>
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width: 140px">
        <el-option v-for="(meta, code) in STATUS_META" :key="code" :label="meta.label" :value="code" />
      </el-select>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </template>

    <p class="tip">
      待审批 <strong class="ml-num">{{ pendingCount }}</strong> 条。批准前请核对支持工单号与访问目的；批准后授权只在申请时长内有效。
    </p>

    <section class="panel">
      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>
      <StateBlock v-else-if="filteredRows.length === 0" title="暂无敏感访问申请" desc="总部管理员提交支持工单后会出现在这里" />
      <el-table v-else :data="filteredRows" row-key="id" size="small">
        <el-table-column prop="id" label="申请号" width="80" />
        <el-table-column label="申请人" width="120">
          <template #default="{ row }">{{ row.requesterName || `账号 #${row.requesterUserId}` }}</template>
        </el-table-column>
        <el-table-column label="验光单" width="110">
          <template #default="{ row }">#{{ row.targetId }}</template>
        </el-table-column>
        <el-table-column prop="ticketNo" label="支持工单" min-width="130" />
        <el-table-column prop="reason" label="访问目的" min-width="220" show-overflow-tooltip />
        <el-table-column label="时长" width="80">
          <template #default="{ row }"><span class="ml-num">{{ row.requestedMinutes }}</span> 分钟</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="statusMeta(row.status).type">{{ statusMeta(row.status).label }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="审批信息" min-width="180">
          <template #default="{ row }">
            <div v-if="row.approverName">
              {{ row.approverName }}
              <span class="sub"> · {{ dateTimeText(row.approveTime) }}</span>
            </div>
            <div v-if="row.approveComment" class="sub">{{ row.approveComment }}</div>
            <span v-if="!row.approverName && !row.approveComment" class="sub">—</span>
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
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 'PENDING'">
              <el-button link type="primary" size="small" @click="openAction(row, 'approve')">批准</el-button>
              <el-button link type="danger" size="small" @click="openAction(row, 'reject')">拒绝</el-button>
            </template>
            <el-button
              v-else-if="row.status === 'APPROVED'"
              link
              type="danger"
              size="small"
              @click="revoke(row)"
            >
              撤销授权
            </el-button>
            <span v-else class="sub">—</span>
          </template>
        </el-table-column>
      </el-table>
      <div class="panel-foot">
        <el-pagination
          v-model:current-page="page"
          layout="prev, pager, next, total"
          :page-size="PAGE_SIZE"
          :total="total"
          size="small"
          @current-change="load"
        />
      </div>
    </section>

    <el-dialog
      v-model="actionVisible"
      :title="actionMode === 'approve' ? '批准访问申请' : '拒绝访问申请'"
      width="500px"
      destroy-on-close
    >
      <el-alert
        v-if="actionTarget"
        :closable="false"
        :type="actionMode === 'approve' ? 'info' : 'warning'"
        show-icon
        :title="`申请 #${actionTarget.id} · 验光单 #${actionTarget.targetId}`"
        :description="`工单 ${actionTarget.ticketNo}｜目的：${actionTarget.reason}｜申请 ${actionTarget.requestedMinutes} 分钟`"
        style="margin-bottom: 14px"
      />
      <el-form label-width="88px">
        <el-form-item :label="actionMode === 'approve' ? '审批说明' : '拒绝原因'" :required="actionMode === 'reject'">
          <el-input
            v-model="actionComment"
            type="textarea"
            :rows="3"
            maxlength="300"
            show-word-limit
            :placeholder="actionMode === 'approve' ? '选填，会写入审批记录' : '请说明拒绝原因，会写入审计日志'"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="actionVisible = false">取消</el-button>
        <el-button
          :type="actionMode === 'approve' ? 'primary' : 'danger'"
          :loading="actionSaving"
          @click="submitAction"
        >
          {{ actionMode === 'approve' ? '确认批准' : '确认拒绝' }}
        </el-button>
      </template>
    </el-dialog>
  </ConsoleShell>
</template>

<style scoped>
.tip {
  margin: 0 0 var(--ml-gap-3);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
  line-height: 1.6;
}

.sub {
  font-size: 11px;
  color: var(--ml-ink-3);
}
</style>
