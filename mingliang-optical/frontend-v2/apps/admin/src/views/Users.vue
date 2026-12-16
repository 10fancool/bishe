<script setup>
import EmployeeEditor from '@/components/EmployeeEditor.vue'
import UserAccessPanel from '@/components/UserAccessPanel.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText, roleName } from '@ml/shared'
import { api, session } from '@/session'

const ROLE_OPTIONS = [
  { value: 'SALES', label: '店员' },
  { value: 'OPTOMETRY', label: '验光师' },
  { value: 'LAB', label: '加工技师' },
  { value: 'QC', label: '质检员' }
]

const loading = ref(false)
const failed = ref('')
const rows = ref([])
const stores = ref([])
const page = ref(1)
const pageSize = 20
const total = ref(0)
/** 行内异步操作去重：按账号 id 记录进行中的请求 */
const pending = ref(new Set())
const isPending = (id) => id != null && pending.value.has(id)
/** 账号启停后端只开放给系统管理员 */
const isSystemAdmin = computed(() => (session.user?.roles || []).includes('SYS_ADMIN'))

/** 可分配的永久岗位；总部运营岗位只有系统管理员能分配，与后端保持一致 */
const EMPLOYEE_ROLE_OPTIONS = computed(() => {
  const options = [
    { value: 'SALES', label: '店员' },
    { value: 'OPTOMETRY', label: '验光师' },
    { value: 'LAB', label: '加工技师' },
    { value: 'QC', label: '质检员' },
    { value: 'STORE_MGR', label: '店长' },
    { value: 'ORDER_AUDIT', label: '订单审核' }
  ]
  if (isSystemAdmin.value) {
    options.push({ value: 'HQ_OPS', label: '总部运营' })
  }
  return options
})

/** 本页管理员工账号；顾客账号在会员管理中维护 */
const employeeRows = computed(() => rows.value.filter((row) => row.memberId == null))

/* ---------------- 新增员工 / 调店 / 永久岗位 ---------------- */
const employeeEditor = ref(null)
const openCreate = () => employeeEditor.value?.open()

const transferVisible = ref(false)
const transferSaving = ref(false)
const transferTarget = ref(null)
const transferStoreId = ref(null)

const roleVisible = ref(false)
const roleSaving = ref(false)
const roleTarget = ref(null)
const roleToAdd = ref('SALES')

const permanentRoles = computed(() => (roleTarget.value?.roles || []).filter((role) => !role.expireAt))

const activeTab = ref('accounts')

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

const revokeVisible = ref(false)
const revokeSaving = ref(false)
const revokeTarget = ref(null)
const revokeRoleCode = ref('')
const revokeOptions = ref([])

const storeName = (id) => stores.value.find((store) => store.id === id)?.name || (id ? `门店 ${id}` : '总部 / 全部门店')
const isSelf = (row) => row?.id != null && row.id === session.user?.userId
const temporaryRoles = (row) => (row.roles || []).filter((role) => role.expireAt)
const hasTemporaryRoles = (row) => temporaryRoles(row).length > 0

function formatDateTime(date) {
  const pad = (value) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function defaultExpireAt() {
  return formatDateTime(new Date(Date.now() + 24 * 60 * 60 * 1000))
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const [userRows, storeRows] = await Promise.all([
      api.userAdmin.users(page.value, pageSize),
      api.store.list().catch(() => [])
    ])
    rows.value = Array.isArray(userRows) ? userRows : userRows?.list || []
    total.value = Number(userRows?.total || rows.value.length)
    stores.value = storeRows || []
  } catch (error) {
    failed.value = error?.message || '账号列表加载失败'
    rows.value = []
  } finally {
    loading.value = false
  }
}

/* ---------------- 新增员工 / 调店 / 永久岗位 ---------------- */

function openTransfer(row) {
  transferTarget.value = row
  transferStoreId.value = row.storeId ?? null
  transferVisible.value = true
}

async function submitTransfer() {
  if (transferSaving.value) return
  if (!transferStoreId.value) {
    ElMessage.warning('请选择目标门店')
    return
  }
  const target = transferTarget.value
  try {
    await ElMessageBox.confirm(
      `确认将「${target.realName || target.username}」从 ${storeName(target.storeId)} 调至 ${storeName(transferStoreId.value)}？调店后旧登录会话立即失效。`,
      '调整门店归属',
      { type: 'warning', confirmButtonText: '确认调店' }
    )
  } catch {
    return
  }
  transferSaving.value = true
  try {
    await api.userAdmin.transferStore(target.id, transferStoreId.value)
    ElMessage.success('门店归属已更新，员工需重新登录')
    transferVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '调店失败')
  } finally {
    transferSaving.value = false
  }
}

const addableRoleOptions = computed(() => {
  const held = new Set(permanentRoles.value.map((role) => role.roleCode))
  return EMPLOYEE_ROLE_OPTIONS.value.filter((option) => !held.has(option.value))
})

function openRoles(row) {
  roleTarget.value = row
  roleToAdd.value = ''
  roleVisible.value = true
  const options = EMPLOYEE_ROLE_OPTIONS.value.filter(
    (option) => !(row.roles || []).some((role) => role.roleCode === option.value && !role.expireAt)
  )
  roleToAdd.value = options[0]?.value || ''
}

async function refreshRoleTarget() {
  const id = roleTarget.value?.id
  await load()
  if (id) {
    roleTarget.value = rows.value.find((row) => row.id === id) || roleTarget.value
  }
  if (!addableRoleOptions.value.length) {
    roleToAdd.value = ''
  }
}

async function addPermanentRole() {
  if (roleSaving.value) return
  if (!roleToAdd.value) {
    ElMessage.warning('请选择要分配的岗位')
    return
  }
  const target = roleTarget.value
  roleSaving.value = true
  try {
    await api.userAdmin.grantPermanentRole(target.id, roleToAdd.value)
    ElMessage.success(`已分配永久岗位「${roleName(roleToAdd.value)}」`)
    await refreshRoleTarget()
  } catch (error) {
    ElMessage.error(error?.message || '分配岗位失败')
  } finally {
    roleSaving.value = false
  }
}

async function removePermanentRole(roleCode) {
  if (roleSaving.value) return
  const target = roleTarget.value
  try {
    await ElMessageBox.confirm(
      `确认撤销「${target.realName || target.username}」的永久岗位「${roleName(roleCode)}」？撤销后下一次请求立即生效。`,
      '撤销永久岗位',
      { type: 'warning', confirmButtonText: '确认撤销' }
    )
  } catch {
    return
  }
  roleSaving.value = true
  try {
    await api.userAdmin.revokePermanentRole(target.id, roleCode)
    ElMessage.success('永久岗位已撤销')
    await refreshRoleTarget()
  } catch (error) {
    ElMessage.error(error?.message || '撤销失败')
  } finally {
    roleSaving.value = false
  }
}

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
  try {
    await form.validate()
  } catch {
    return
  }
  const target = grantTarget.value
  try {
    await ElMessageBox.confirm(
      `确认给「${target.realName || target.username}」临时授予角色「${roleName(grantForm.roleCode)}」至 ${grantForm.expireAt}？授权依据会写入审计。`,
      '临时授权确认',
      { type: 'warning', confirmButtonText: '确认授权' }
    )
  } catch {
    return
  }
  grantSaving.value = true
  try {
    await api.userAdmin.grantRole(target.id, {
      roleCode: grantForm.roleCode,
      expireAt: grantForm.expireAt,
      reason: grantForm.reason.trim()
    })
    ElMessage.success('临时授权已生效，下一次请求开始按新角色鉴权')
    grantVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '授权失败')
  } finally {
    grantSaving.value = false
  }
}

function openRevoke(row) {
  const options = temporaryRoles(row)
  if (!options.length) {
    ElMessage.warning('该账号没有可撤销的临时岗位')
    return
  }
  revokeTarget.value = row
  revokeOptions.value = options
  revokeRoleCode.value = options[0].roleCode
  revokeVisible.value = true
}

async function submitRevoke() {
  if (revokeSaving.value) return
  if (!revokeRoleCode.value) {
    ElMessage.warning('请选择要撤销的临时岗位')
    return
  }
  const target = revokeTarget.value
  try {
    await ElMessageBox.confirm(
      `确认撤销「${target.realName || target.username}」的临时岗位「${roleName(revokeRoleCode.value)}」？撤销后下一次请求立即生效。`,
      '撤销临时授权',
      { type: 'warning', confirmButtonText: '确认撤销' }
    )
  } catch {
    return
  }
  revokeSaving.value = true
  try {
    await api.userAdmin.revokeRole(target.id, revokeRoleCode.value)
    ElMessage.success('临时岗位已撤销')
    revokeVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '撤销失败')
  } finally {
    revokeSaving.value = false
  }
}

async function toggleStatus(row) {
  const key = `status:${row?.id}`
  if (!row || isPending(key)) return
  const enabling = row.status !== 1
  pending.value.add(key)
  try {
    await ElMessageBox.confirm(
      enabling
        ? `确认重新启用账号「${row.username}」？`
        : `停用账号「${row.username}」后其旧会话立即失效，是否继续？`,
      enabling ? '启用账号' : '停用账号',
      { type: 'warning', confirmButtonText: enabling ? '启用' : '停用并下线' }
    )
  } catch {
    pending.value.delete(key)
    return
  }
  try {
    await api.userAdmin.status(row.id, enabling)
    ElMessage.success(enabling ? '账号已启用' : '账号已停用并撤销旧会话')
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  } finally {
    pending.value.delete(key)
  }
}

async function forceLogout(row) {
  const key = `logout:${row?.id}`
  if (!row || isPending(key)) return
  pending.value.add(key)
  try {
    await ElMessageBox.confirm(
      `确认让账号「${row.username}」的所有会话立即失效？该账号需要重新登录。`,
      '强制下线',
      { type: 'warning', confirmButtonText: '强制下线' }
    )
  } catch {
    pending.value.delete(key)
    return
  }
  try {
    await api.userAdmin.forceLogout(row.id)
    ElMessage.success('旧会话已撤销')
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  } finally {
    pending.value.delete(key)
  }
}

async function resetPassword(row) {
  if (!row) return
  let password = ''
  try {
    const result = await ElMessageBox.prompt(
      `为账号「${row.username}」设置新密码（至少 8 位）。保存后该账号所有旧会话立即失效。`,
      '重置密码',
      {
        confirmButtonText: '确认重置',
        cancelButtonText: '取消',
        inputType: 'password',
        inputValidator: (value) => (value && value.length >= 8 ? true : '新密码至少 8 位')
      }
    )
    password = result.value
  } catch {
    return
  }
  try {
    await api.userAdmin.resetPassword(row.id, password)
    ElMessage.success('密码已重置，旧会话已撤销')
  } catch (error) {
    ElMessage.error(error?.message || '重置失败')
  }
}

onMounted(() => {
  load()
  if (isSystemAdmin.value) loadAccess()
})
</script>

<template>
  <div class="admin-page">
    <el-tabs v-model="activeTab">
      <el-tab-pane label="员工账号" name="accounts">
        <div class="admin-toolbar">
          <div class="admin-actions">
            <el-button :loading="loading" @click="load">刷新</el-button>
            <el-button type="primary" @click="openCreate">新增员工</el-button>
          </div>
        </div>

        <div class="admin-panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <el-table
        v-else
        v-loading="loading"
        :data="employeeRows"
        row-key="id"
        empty-text="暂无员工账号"
      >
        <el-table-column label="账号" min-width="150">
          <template #default="{ row }">
            <b>{{ row.realName || row.username }}</b>
            <div class="admin-sub ml-num">{{ row.username }}</div>
          </template>
        </el-table-column>
        <el-table-column label="手机号" width="130">
          <template #default="{ row }">
            <span class="ml-num">{{ row.phone || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="门店" width="160">
          <template #default="{ row }">{{ storeName(row.storeId) }}</template>
        </el-table-column>
        <el-table-column label="角色" min-width="260">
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
                <template v-if="role.expireAt"> · 至 {{ dateTimeText(role.expireAt) }}</template>
              </el-tag>
            </div>
            <span v-else class="admin-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="84">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="480" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openTransfer(row)">调店</el-button>
            <el-button link type="primary" size="small" @click="openRoles(row)">岗位</el-button>
            <el-button link type="primary" size="small" @click="openGrant(row)">临时授权</el-button>
            <el-button link size="small" @click="resetPassword(row)">重置密码</el-button>
            <el-tooltip
              :disabled="hasTemporaryRoles(row)"
              content="该账号没有可撤销的临时岗位"
              placement="top"
            >
              <span class="action-wrap">
                <el-button
                  link
                  type="danger"
                  size="small"
                  :disabled="!hasTemporaryRoles(row)"
                  @click="openRevoke(row)"
                >
                  撤销临时
                </el-button>
              </span>
            </el-tooltip>
            <el-tooltip
              :disabled="!isSelf(row)"
              content="不能对当前登录账号执行该操作"
              placement="top"
            >
              <span class="action-wrap">
                <el-button
                  link
                  type="danger"
                  size="small"
                  :disabled="isSelf(row)"
                  :loading="isPending(`logout:${row.id}`)"
                  @click="forceLogout(row)"
                >
                  强制下线
                </el-button>
              </span>
            </el-tooltip>
            <el-tooltip
              v-if="isSystemAdmin"
              :disabled="!isSelf(row)"
              content="不能对当前登录账号执行该操作"
              placement="top"
            >
              <span class="action-wrap">
                <el-button
                  link
                  :type="row.status === 1 ? 'danger' : 'success'"
                  size="small"
                  :disabled="isSelf(row)"
                  :loading="isPending(`status:${row.id}`)"
                  @click="toggleStatus(row)"
                >
                  {{ row.status === 1 ? '停用' : '启用' }}
                </el-button>
              </span>
            </el-tooltip>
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
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="isSystemAdmin" label="敏感访问工单" name="access">
        <UserAccessPanel :stores="stores" />
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="grantVisible" title="临时岗位授权" width="520px" destroy-on-close>
      <el-alert
        v-if="grantTarget"
        :closable="false"
        type="warning"
        show-icon
        :title="`被授权人：${grantTarget.realName || grantTarget.username}`"
        description="临时岗位最长 7 天，到期自动失效；授权依据会写入审计日志。"
        style="margin-bottom: 14px"
      />
      <el-form ref="grantFormRef" :model="grantForm" :rules="grantRules" label-width="92px">
        <el-form-item label="临时岗位" prop="roleCode">
          <el-select v-model="grantForm.roleCode" style="width: 100%">
            <el-option
              v-for="option in ROLE_OPTIONS"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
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
          <el-input
            v-model="grantForm.reason"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="例如：11 月 18 日下午临时支援验光岗，店长张敏批准"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="grantVisible = false">取消</el-button>
        <el-button type="primary" :loading="grantSaving" @click="submitGrant">确认授权</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="revokeVisible" title="撤销临时岗位" width="440px" destroy-on-close>
      <el-alert
        v-if="revokeTarget"
        :closable="false"
        type="warning"
        show-icon
        :title="`目标账号：${revokeTarget.realName || revokeTarget.username}`"
        description="撤销后下一次请求立即失去该岗位权限。"
        style="margin-bottom: 14px"
      />
      <el-radio-group v-model="revokeRoleCode" class="revoke-list">
        <el-radio v-for="role in revokeOptions" :key="role.roleCode" :value="role.roleCode" border>
          {{ role.roleName || roleName(role.roleCode) }}
          <span class="admin-muted">· 至 {{ dateTimeText(role.expireAt) }}</span>
        </el-radio>
      </el-radio-group>
      <template #footer>
        <el-button @click="revokeVisible = false">取消</el-button>
        <el-button type="danger" :loading="revokeSaving" @click="submitRevoke">确认撤销</el-button>
      </template>
    </el-dialog>

    <EmployeeEditor ref="employeeEditor" :stores="stores" :role-options="EMPLOYEE_ROLE_OPTIONS" @saved="load" />

    <el-dialog v-model="transferVisible" title="调整门店归属" width="460px" destroy-on-close>
      <el-alert
        v-if="transferTarget"
        :closable="false"
        type="warning"
        show-icon
        :title="`员工：${transferTarget.realName || transferTarget.username}`"
        :description="`当前门店：${storeName(transferTarget.storeId)}；调店后旧登录会话立即失效。`"
        style="margin-bottom: 14px"
      />
      <el-form label-width="92px">
        <el-form-item label="目标门店" required>
          <el-select v-model="transferStoreId" placeholder="选择目标门店" style="width: 100%">
            <el-option v-for="store in stores" :key="store.id" :label="store.name" :value="store.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="transferVisible = false">取消</el-button>
        <el-button type="primary" :loading="transferSaving" @click="submitTransfer">确认调店</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="roleVisible" title="永久岗位管理" width="540px" destroy-on-close>
      <el-alert
        v-if="roleTarget"
        :closable="false"
        type="info"
        show-icon
        :title="`员工：${roleTarget.realName || roleTarget.username}`"
        description="永久岗位长期有效；临时岗位请在账号列表用「临时授权」分配，最长 7 天。"
        style="margin-bottom: 14px"
      />
      <div class="role-current">
        <span class="role-label">当前永久岗位</span>
        <div class="admin-tag-row">
          <el-tag
            v-for="role in permanentRoles"
            :key="role.roleCode"
            type="info"
            size="small"
            closable
            @close="removePermanentRole(role.roleCode)"
          >
            {{ role.roleName || roleName(role.roleCode) }}
          </el-tag>
          <span v-if="permanentRoles.length === 0" class="admin-muted">暂无永久岗位</span>
        </div>
      </div>
      <div class="role-add">
        <el-select v-model="roleToAdd" placeholder="选择要分配的岗位" style="width: 240px" :disabled="!addableRoleOptions.length">
          <el-option
            v-for="option in addableRoleOptions"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
        <el-button type="primary" :loading="roleSaving" :disabled="!roleToAdd" @click="addPermanentRole">分配岗位</el-button>
      </div>
      <template #footer>
        <el-button @click="roleVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.revoke-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}

.revoke-list :deep(.el-radio) {
  margin-right: 0;
}

.action-wrap {
  display: inline-flex;
  align-items: center;
}

.admin-tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.role-current {
  padding: 4px 0 14px;
}

.role-label {
  display: block;
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--ml-ink-3);
}

.role-add {
  display: flex;
  align-items: center;
  gap: 10px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: var(--ml-gap-3) var(--ml-gap-4);
}
</style>
