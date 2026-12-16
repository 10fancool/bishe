<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText, roleName } from '@ml/shared'
import { api } from '@/session'

const LEVELS = [
  { value: 'FULL', label: '完整披露', hint: '可查看原始验光参数' },
  { value: 'MASKED', label: '脱敏', hint: '只能看到脱敏摘要' },
  { value: 'HIDDEN', label: '隐藏', hint: '完全不可见' }
]

const LEVEL_MAP = Object.fromEntries(LEVELS.map((level) => [level.value, level]))
const levelLabel = (code) => LEVEL_MAP[code]?.label || code || '—'
const levelTone = (code) => ({ FULL: 'success', MASKED: 'warning', HIDDEN: 'danger' }[code] || 'info')

const loading = ref(false)
const failed = ref('')
const policies = ref([])
const history = ref([])
const historyLoading = ref(false)
const historyFailed = ref('')

const editVisible = ref(false)
const editSaving = ref(false)
const editTarget = ref(null)
const editFormRef = ref(null)
const editForm = reactive({ accessLevel: 'MASKED', reason: '' })

const editRules = {
  accessLevel: [{ required: true, message: '请选择披露级别', trigger: 'change' }],
  reason: [{ required: true, message: '请填写变更依据', trigger: 'blur' }]
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    policies.value = (await api.optometry.policies()) || []
  } catch (error) {
    failed.value = error?.message || '字段策略加载失败'
    policies.value = []
  } finally {
    loading.value = false
  }
}

async function loadHistory() {
  historyLoading.value = true
  historyFailed.value = ''
  try {
    history.value = (await api.optometry.policyHistory()) || []
  } catch (error) {
    historyFailed.value = error?.message || '变更历史加载失败'
    history.value = []
  } finally {
    historyLoading.value = false
  }
}

function openEdit(row) {
  editTarget.value = row
  editForm.accessLevel = row.accessLevel || 'MASKED'
  editForm.reason = ''
  editVisible.value = true
}

async function submitEdit() {
  if (editSaving.value) return
  const form = editFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  editSaving.value = true
  try {
    await api.optometry.savePolicy({
      roleCode: editTarget.value.roleCode,
      accessLevel: editForm.accessLevel,
      reason: editForm.reason.trim()
    })
    ElMessage.success(`「${roleName(editTarget.value.roleCode)}」的字段披露策略已更新`)
    editVisible.value = false
    await Promise.all([load(), loadHistory()])
  } catch (error) {
    ElMessage.error(error?.message || '策略保存失败')
  } finally {
    editSaving.value = false
  }
}

onMounted(async () => {
  await load()
  await loadHistory()
})
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="admin-panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <el-table
        v-else
        v-loading="loading"
        :data="policies"
        row-key="id"
        empty-text="暂无字段披露策略"
      >
        <el-table-column label="岗位" min-width="140">
          <template #default="{ row }">{{ roleName(row.roleCode) }}</template>
        </el-table-column>
        <el-table-column label="业务对象" width="130">
          <template #default="{ row }">
            {{ row.businessObject === 'OPTOMETRY' ? '验光记录' : row.businessObject }}
          </template>
        </el-table-column>
        <el-table-column label="披露级别" width="130">
          <template #default="{ row }">
            <el-tag :type="levelTone(row.accessLevel)" size="small">
              {{ levelLabel(row.accessLevel) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="版本" width="80">
          <template #default="{ row }">
            <span class="ml-num">v{{ row.version }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最近修改" width="150">
          <template #default="{ row }">{{ dateTimeText(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="修改人" width="120">
          <template #default="{ row }">{{ row.updatedBy || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="96" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">调整</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="admin-panel">
      <div class="admin-panel-head">
        <h3>变更历史</h3>
        <span class="more">最近 100 条</span>
      </div>
      <StateBlock v-if="historyFailed" state="error" :desc="historyFailed">
        <el-button size="small" @click="loadHistory">重试</el-button>
      </StateBlock>
      <el-table
        v-else
        v-loading="historyLoading"
        :data="history"
        size="small"
        row-key="id"
        empty-text="暂无策略变更记录"
      >
        <el-table-column label="时间" width="150">
          <template #default="{ row }">{{ dateTimeText(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="岗位" width="120">
          <template #default="{ row }">{{ roleName(row.roleCode) }}</template>
        </el-table-column>
        <el-table-column label="变更" width="180">
          <template #default="{ row }">
            {{ levelLabel(row.oldLevel) }} → {{ levelLabel(row.newLevel) }}
          </template>
        </el-table-column>
        <el-table-column label="版本" width="76">
          <template #default="{ row }">
            <span class="ml-num">v{{ row.version }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作人" width="120">
          <template #default="{ row }">{{ row.changedBy || '—' }}</template>
        </el-table-column>
        <el-table-column prop="reason" label="变更依据" min-width="260" show-overflow-tooltip>
          <template #default="{ row }">{{ row.reason || '—' }}</template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="editVisible" title="调整字段披露策略" width="500px" destroy-on-close>
      <el-alert
        v-if="editTarget"
        :closable="false"
        type="info"
        show-icon
        :title="`岗位：${roleName(editTarget.roleCode)}（当前 ${levelLabel(editTarget.accessLevel)} · v${editTarget.version}）`"
        description="调高披露级别会记录变更人、依据与版本。"
        style="margin-bottom: 14px"
      />
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="96px">
        <el-form-item label="披露级别" prop="accessLevel">
          <el-radio-group v-model="editForm.accessLevel" class="level-list">
            <el-radio v-for="level in LEVELS" :key="level.value" :value="level.value" border>
              {{ level.label }}
              <span class="admin-muted">· {{ level.hint }}</span>
            </el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="变更依据" prop="reason">
          <el-input
            v-model="editForm.reason"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="如：排障查看完整参数，工单号 OPS-2026-018"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="editSaving" @click="submitEdit">确认调整</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.level-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.level-list :deep(.el-radio) {
  margin-right: 0;
}
</style>
