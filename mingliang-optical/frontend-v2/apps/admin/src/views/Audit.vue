<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText } from '@ml/shared'
import { downloadBlob } from '@ml/api'
import { api } from '@/session'

const ACTION_LABELS = {
  LOGIN: ['登录', 'primary'],
  LOGIN_RATE_LIMIT: ['登录限流', 'danger'],
  REGISTER: ['注册', 'success'],
  ORDER_ADVANCE: ['订单流转', 'warning'],
  PICKUP: ['取镜核销', 'success'],
  RX_REVIEW: ['处方复核', 'danger'],
  POINTS: ['积分调整', 'info'],
  USER_ENABLE: ['启用账号', 'success'],
  USER_DISABLE: ['停用账号', 'danger'],
  USER_REVOKE_SESSION: ['强制下线', 'warning'],
  ROLE_GRANT_TEMP: ['临时授权', 'warning'],
  ROLE_REVOKE_TEMP: ['撤销临时授权', 'info'],
  RESOURCE_GRANT: ['单据授权', 'warning'],
  RESOURCE_REVOKE: ['撤销单据授权', 'info'],
  ACCESS_REQUEST: ['敏感访问申请', 'warning'],
  ACCESS_APPROVE: ['批准敏感访问', 'success'],
  ACCESS_REJECT: ['拒绝敏感访问', 'danger'],
  ACCESS_REVOKE: ['撤销敏感访问', 'info']
}

const loading = ref(false)
const failed = ref('')
const rows = ref([])
const keyword = ref('')
const page = ref(1)
const pageSize = 20
const total = ref(0)
const exportLoading = ref(false)

const actionLabel = (action) => ACTION_LABELS[action]?.[0] || action || '其他'
const actionTone = (action) => ACTION_LABELS[action]?.[1] || 'info'

async function load() {
  loading.value = true
  failed.value = ''
  try {
    // 动作关键字走后端过滤；翻页与筛选都重新拉取当前页
    const data = await api.audit.list({
      action: keyword.value.trim() || undefined,
      page: page.value,
      size: pageSize
    })
    rows.value = data?.list || []
    total.value = data?.total || 0
  } catch (error) {
    failed.value = error?.message || '审计日志加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

/** 动作关键字变化后回到第一页再查 */
function search() {
  page.value = 1
  load()
}

async function exportAudit() {
  if (exportLoading.value) return
  exportLoading.value = true
  try {
    const blob = await api.audit.exportCsv({ action: keyword.value.trim() || undefined })
    const stamp = new Date().toISOString().slice(0, 19).replace(/[-:T]/g, '')
    downloadBlob(blob, `audit-${stamp}.csv`)
  } catch (e) {
    ElMessage.error(e.message || '导出失败')
  } finally {
    exportLoading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-input
          v-model="keyword"
          clearable
          placeholder="动作关键字，如 LOGIN / ROLE / ACCESS"
          style="width: 270px"
          @keyup.enter="search"
          @clear="search"
        />
        <el-button :loading="loading" type="primary" @click="load">刷新</el-button>
        <el-button :loading="exportLoading" @click="exportAudit">导出</el-button>
      </div>
    </div>

    <div class="admin-panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <template v-else>
        <el-table
          v-loading="loading"
          :data="rows"
          row-key="id"
          empty-text="没有匹配的审计记录"
        >
        <el-table-column label="时间" width="150">
          <template #default="{ row }">
            <span class="ml-num">{{ dateTimeText(row.createTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作人" width="120">
          <template #default="{ row }">{{ row.username || '—' }}</template>
        </el-table-column>
        <el-table-column label="门店" width="80">
          <template #default="{ row }">
            <span class="ml-num">{{ row.storeId ?? '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="角色" width="150">
          <template #default="{ row }">
            <span class="ml-num">{{ row.roleCode || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="86">
          <template #default="{ row }">
            <el-tag :type="row.result === 'SUCCESS' ? 'success' : 'info'" size="small">
              {{ row.result || '—' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="动作" width="150">
          <template #default="{ row }">
            <el-tag :type="actionTone(row.action)" size="small">{{ actionLabel(row.action) }}</el-tag>
            <div class="admin-sub ml-num">{{ row.action || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="detail" label="详情" min-width="320" show-overflow-tooltip>
          <template #default="{ row }">{{ row.detail || '—' }}</template>
        </el-table-column>
        <el-table-column label="IP" width="130">
          <template #default="{ row }">
            <span class="ml-num">{{ row.ip || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="traceId" width="180">
          <template #default="{ row }">
            <span class="ml-num trace">{{ row.traceId || '—' }}</span>
          </template>
        </el-table-column>
        </el-table>
        <div class="pager">
          <el-pagination
            layout="prev, pager, next, total"
            size="small"
            :page-size="pageSize"
            :current-page="page"
            :total="total"
            :disabled="loading"
            @current-change="(p) => { page = p; load() }"
          />
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
.pager {
  display: flex;
  justify-content: flex-end;
  padding: var(--ml-gap-3) var(--ml-gap-4);
  border-top: 1px solid var(--ml-line);
}

.trace {
  font-size: 11px;
  color: var(--ml-ink-2);
  word-break: break-all;
}
</style>
