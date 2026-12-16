<script setup>
/**
 * 本店员工授权（店长）：临时岗位授权 + 单据级复核授权。
 *
 * 后端已按登录角色收口：
 * - STORE_MGR 只能看到并管理本门店账号（UserAdminService.listUsers / checkGrantScope）；
 * - HQ_OPS / SYS_ADMIN 可见全部账号；
 * - 临时岗位白名单：店员 / 验光师 / 加工技师 / 质检员，最长 7 天；
 * - 单据级授权当前仅支持「指定验光单的复核（RX_REVIEW）」，到期自动失效。
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ConsoleShell from '@/components/ConsoleShell.vue'
import { dateTimeText, roleName } from '@ml/shared'
import { api, hasAnyRole, session } from '@/session'

const ROLE_OPTIONS = [
  { value: 'SALES', label: '店员' },
  { value: 'OPTOMETRY', label: '验光师' },
  { value: 'LAB', label: '加工技师' },
  { value: 'QC', label: '质检员' }
]

const loading = ref(false)
const failed = ref('')
const rows = ref([])
const page = ref(1)
const PAGE_SIZE = 20
const total = ref(0)
const canManage = computed(() => hasAnyRole(['STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']))

const grantVisible = ref(false)
const grantSaving = ref(false)
const grantTarget = ref(null)
const grantFormRef = ref(null)
const grantForm = reactive({ roleCode: 'SALES', expireAt: '', reason: '' })
const grantRules = {
  roleCode: [{ required: true, message: '请选择临时岗位', trigger: 'change' }],
  expireAt: [{ required: true, message: '请选择到期时间', trigger: 'change' }],
  reason: [{ required: true, message: '请填写授权依据', trigger: 'blur' }]
}

const rxVisible = ref(false)
const rxSaving = ref(false)
const rxTarget = ref(null)
const rxFormRef = ref(null)
const rxForm = reactive({ resourceId: '', expireAt: '', reason: '' })
const rxRules = {
  resourceId: [{ required: true, message: '请输入验光单 ID', trigger: 'blur' }],
  expireAt: [{ required: true, message: '请选择到期时间', trigger: 'change' }],
  reason: [{ required: true, message: '请填写授权依据', trigger: 'blur' }]
}

function formatDateTime(date) {
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}
function defaultExpireAt() {
  return formatDateTime(new Date(Date.now() + 24 * 60 * 60 * 1000))
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const data = await api.userAdmin.users(page.value, PAGE_SIZE)
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total || rows.value.length)
  } catch (error) {
    failed.value = error?.message || '账号列表加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

onMounted(load)

const temporaryRoles = (row) => (row.roles || []).filter((role) => role.expireAt)
const hasTemporaryRoles = (row) => temporaryRoles(row).length > 0
const storeText = (id) => (id ? `门店 ${id}` : '总部 / 全部门店')
const isSelf = (row) => row?.id != null && row.id === session.user?.userId

function openGrant(row) {
  grantTarget.value = row
  grantForm.roleCode = ROLE_OPTIONS[0].value
  grantForm.expireAt = defaultExpireAt()
  grantForm.reason = ''
  grantVisible.value = true
}

async function submitGrant() {
  if (grantSaving.value) return
  const form = grantFormRef.value
  if (!form) return
  try { await form.validate() } catch { return }
  const target = grantTarget.value
  try {
    await ElMessageBox.confirm(
      `确认给「${target.realName || target.username}」临时授予「${roleName(grantForm.roleCode)}」岗位至 ${grantForm.expireAt}？授权依据会写入审计。`,
      '临时授权确认',
      { type: 'warning', confirmButtonText: '确认授权' }
    )
  } catch { return }
  grantSaving.value = true
  try {
    await api.userAdmin.grantRole(target.id, {
      roleCode: grantForm.roleCode,
      expireAt: grantForm.expireAt,
      reason: grantForm.reason.trim()
    })
    ElMessage.success('临时授权已生效，下一次请求开始按新岗位鉴权')
    grantVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '授权失败')
  } finally {
    grantSaving.value = false
  }
}

async function revokeTemporary(row, roleCode) {
  try {
    await ElMessageBox.confirm(
      `确认撤销「${row.realName || row.username}」的临时岗位「${roleName(roleCode)}」？撤销后下一次请求立即生效。`,
      '撤销临时授权',
      { type: 'warning', confirmButtonText: '确认撤销' }
    )
  } catch { return }
  try {
    await api.userAdmin.revokeRole(row.id, roleCode)
    ElMessage.success('临时岗位已撤销')
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '撤销失败')
  }
}

function openRxGrant(row) {
  rxTarget.value = row
  rxForm.resourceId = ''
  rxForm.expireAt = defaultExpireAt()
  rxForm.reason = ''
  rxVisible.value = true
}

async function submitRxGrant() {
  if (rxSaving.value) return
  const form = rxFormRef.value
  if (!form) return
  try { await form.validate() } catch { return }
  const target = rxTarget.value
  const resourceId = Number(rxForm.resourceId)
  if (!Number.isInteger(resourceId) || resourceId <= 0) {
    ElMessage.warning('验光单 ID 必须是正整数')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认授予「${target.realName || target.username}」对验光单 #${resourceId} 的复核权限至 ${rxForm.expireAt}？到期自动失效，授权依据写入审计。`,
      '单据级复核授权',
      { type: 'warning', confirmButtonText: '确认授权' }
    )
  } catch { return }
  rxSaving.value = true
  try {
    await api.userAdmin.grantResource(target.id, {
      permission: 'RX_REVIEW',
      resourceType: 'OPTOMETRY',
      resourceId,
      storeId: target.storeId ?? undefined,
      expireAt: rxForm.expireAt,
      reason: rxForm.reason.trim()
    })
    ElMessage.success('单据级复核授权已生效，被授权人在处方复核页即可看到「复核」按钮')
    rxVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '授权失败')
  } finally {
    rxSaving.value = false
  }
}

async function revokeResource(row, grantId) {
  try {
    await ElMessageBox.confirm('确认撤销该单据级复核授权？撤销后下一次请求立即生效。', '撤销单据授权', {
      type: 'warning',
      confirmButtonText: '确认撤销'
    })
  } catch { return }
  try {
    await api.userAdmin.revokeResource(row.id, grantId)
    ElMessage.success('单据授权已撤销')
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '撤销失败')
  }
}
</script>

<template>
  <ConsoleShell title="本店员工授权">
    <template #actions>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </template>

    <section class="panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>
      <StateBlock v-else-if="loading" state="loading" />
      <StateBlock v-else-if="rows.length === 0" title="本店暂无员工账号" />
      <el-table v-else :data="rows" row-key="id">
        <el-table-column label="员工" min-width="140">
          <template #default="{ row }">
            <b>{{ row.realName || row.username }}</b>
            <div class="admin-sub admin-mono">{{ row.username }}</div>
          </template>
        </el-table-column>
        <el-table-column label="手机号" width="130">
          <template #default="{ row }">{{ row.phone || '—' }}</template>
        </el-table-column>
        <el-table-column label="门店" width="130">
          <template #default="{ row }">{{ storeText(row.storeId) }}</template>
        </el-table-column>
        <el-table-column label="岗位" min-width="220">
          <template #default="{ row }">
            <div v-if="row.roles?.length" class="admin-tag-row">
              <el-tag
                v-for="role in row.roles"
                :key="role.roleCode"
                :type="role.expireAt ? 'warning' : 'info'"
                size="small"
                effect="plain"
              >
                {{ role.roleName || roleName(role.roleCode) }}
                <template v-if="role.expireAt"> · 至 <span class="ml-num">{{ dateTimeText(role.expireAt) }}</span></template>
              </el-tag>
            </div>
            <span v-else class="admin-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="单据级复核授权" min-width="220">
          <template #default="{ row }">
            <div v-if="(row.resourceGrants || []).length" class="admin-tag-row">
              <el-tag v-for="grant in row.resourceGrants" :key="grant.id" type="success" size="small" effect="plain" closable @close="revokeResource(row, grant.id)">
                验光单 #<span class="ml-num">{{ grant.resourceId }}</span> · 至 <span class="ml-num">{{ dateTimeText(grant.expireAt) }}</span>
              </el-tag>
            </div>
            <span v-else class="admin-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="250" fixed="right">
          <template #default="{ row }">
            <template v-if="canManage && !isSelf(row)">
              <el-button link type="primary" size="small" @click="openGrant(row)">临时授权</el-button>
              <el-button
                link
                type="danger"
                size="small"
                :disabled="!hasTemporaryRoles(row)"
                @click="revokeTemporary(row, temporaryRoles(row)[0]?.roleCode)"
              >
                撤销临时
              </el-button>
              <el-button link type="primary" size="small" @click="openRxGrant(row)">单据复核授权</el-button>
            </template>
            <span v-else class="admin-muted">—</span>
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

    <el-dialog v-model="grantVisible" title="临时岗位授权" width="520px" destroy-on-close>
      <el-alert
        v-if="grantTarget"
        :closable="false"
        type="warning"
        show-icon
        :title="`被授权人：${grantTarget.realName || grantTarget.username}`"
        description="最长 7 天，到期自动失效；授权依据写入审计。"
        style="margin-bottom: 14px"
      />
      <el-form ref="grantFormRef" :model="grantForm" :rules="grantRules" label-width="92px">
        <el-form-item label="临时岗位" prop="roleCode">
          <el-select v-model="grantForm.roleCode" style="width: 100%">
            <el-option v-for="option in ROLE_OPTIONS" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="到期时间" prop="expireAt">
          <el-date-picker
            v-model="grantForm.expireAt"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm:ss"
            :clearable="false"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="授权依据" prop="reason">
          <el-input v-model="grantForm.reason" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="例如：11 月 18 日下午临时支援验光岗，店长张敏批准" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="grantVisible = false">取消</el-button>
        <el-button type="primary" :loading="grantSaving" @click="submitGrant">确认授权</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="rxVisible" title="单据级复核授权" width="520px" destroy-on-close>
      <el-alert
        v-if="rxTarget"
        :closable="false"
        type="warning"
        show-icon
        :title="`被授权人：${rxTarget.realName || rxTarget.username}`"
        description="仅对指定验光单开放复核，到期自动失效；适用于代班场景。"
        style="margin-bottom: 14px"
      />
      <el-form ref="rxFormRef" :model="rxForm" :rules="rxRules" label-width="92px">
        <el-form-item label="验光单 ID" prop="resourceId">
          <el-input v-model="rxForm.resourceId" placeholder="处方详情里的记录 ID" />
        </el-form-item>
        <el-form-item label="到期时间" prop="expireAt">
          <el-date-picker
            v-model="rxForm.expireAt"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm:ss"
            :clearable="false"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="授权依据" prop="reason">
          <el-input v-model="rxForm.reason" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="例如：店长请假，指定资深验光师代班复核" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rxVisible = false">取消</el-button>
        <el-button type="primary" :loading="rxSaving" @click="submitRxGrant">确认授权</el-button>
      </template>
    </el-dialog>
  </ConsoleShell>
</template>

<style scoped>
.admin-tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.admin-sub {
  margin-top: 2px;
  font-size: 11px;
  color: var(--ml-ink-3);
}
.admin-mono {
  font-family: var(--ml-font-num);
}
.admin-muted {
  color: var(--ml-ink-3);
  font-size: 12px;
}
</style>
