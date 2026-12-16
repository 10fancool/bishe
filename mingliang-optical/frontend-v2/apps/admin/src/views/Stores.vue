<script setup>
import StoreEditor from '@/components/StoreEditor.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { storeStatus, todayText } from '@ml/shared'
import { api } from '@/session'

const loading = ref(false)
const failed = ref('')
const rows = ref([])
/** 行内营业状态操作去重：按门店 id 记录进行中的请求 */
const pending = ref(new Set())
const isPending = (id) => id != null && pending.value.has(id)

const storeEditor = ref(null)
const openStore = (row) => storeEditor.value?.open(row)

async function disableStore(row) {
  if (!row || isPending(`disable:${row.id}`)) return
  try {
    await ElMessageBox.confirm(
      `确认停用「${row.name}」？停用后顾客端不可选择该门店，历史订单与排班仍保留。`,
      '停用门店',
      { type: 'warning', confirmButtonText: '停用' }
    )
  } catch {
    return
  }
  pending.value.add(`disable:${row.id}`)
  try {
    await api.store.remove(row.id)
    ElMessage.success('门店已停用')
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '停用失败')
  } finally {
    pending.value.delete(`disable:${row.id}`)
  }
}

const optDrawer = ref(false)
const optLoading = ref(false)
const optFailed = ref('')
const optometrists = ref([])
const currentStore = ref(null)

/** 验光师可关联的员工账号：本门店、启用、非顾客、具备验光师岗位 */
const users = ref([])
const optometryAccounts = computed(() => {
  const storeId = currentStore.value?.id
  return (users.value || []).filter(
    (user) =>
      user.storeId === storeId &&
      user.memberId == null &&
      user.status === 1 &&
      (user.roles || []).some((role) => role.roleCode === 'OPTOMETRY')
  )
})

const linkVisible = ref(false)
const linkSaving = ref(false)
const linkTarget = ref(null)
const linkUserId = ref(null)

const optFormVisible = ref(false)
const optFormSaving = ref(false)
const optFormRef = ref(null)
const optForm = reactive(emptyOptForm())

const optRules = {
  name: [{ required: true, message: '请填写验光师姓名', trigger: 'blur' }],
  title: [{ required: true, message: '请填写职称', trigger: 'blur' }]
}

function emptyOptForm() {
  return {
    id: null,
    storeId: null,
    userId: null,
    name: '',
    phone: '',
    gender: '女',
    title: '',
    certNo: '',
    years: null,
    tags: '',
    intro: '',
    hireDate: '',
    status: 1
  }
}

function openOptometrist(row) {
  Object.assign(optForm, emptyOptForm(), row ? { ...row } : {}, {
    storeId: currentStore.value?.id ?? row?.storeId ?? null
  })
  optFormVisible.value = true
}

async function submitOptometrist() {
  if (optFormSaving.value) return
  const form = optFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  optFormSaving.value = true
  try {
    const payload = {
      storeId: optForm.storeId,
      userId: optForm.userId || null,
      name: optForm.name.trim(),
      phone: optForm.phone || null,
      gender: optForm.gender || '女',
      title: optForm.title.trim(),
      certNo: optForm.certNo || null,
      years: optForm.years ?? null,
      tags: optForm.tags || null,
      intro: optForm.intro || null,
      hireDate: optForm.hireDate || null,
      status: optForm.status
    }
    if (optForm.id) {
      await api.optometrist.update(optForm.id, payload)
      ElMessage.success('验光师档案已更新')
    } else {
      await api.optometrist.create(payload)
      ElMessage.success('验光师档案已创建')
    }
    optFormVisible.value = false
    await openOptometrists(currentStore.value)
  } catch (error) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    optFormSaving.value = false
  }
}

async function toggleOptometrist(row) {
  if (!row || isPending(`opt:${row.id}`)) return
  const next = row.status === 1 ? 0 : 1
  pending.value.add(`opt:${row.id}`)
  try {
    await api.optometrist.status(row.id, next)
    ElMessage.success(next === 1 ? '验光师已启用' : '验光师已停用')
    await openOptometrists(currentStore.value)
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  } finally {
    pending.value.delete(`opt:${row.id}`)
  }
}

function accountName(userId) {
  if (!userId) return ''
  const user = (users.value || []).find((item) => item.id === userId)
  return user ? `${user.realName || user.username}（${user.username}）` : `账号 #${userId}`
}

const slotVisible = ref(false)
const slotSaving = ref(false)
const slotTarget = ref(null)
const slotFormRef = ref(null)
const slotForm = reactive(emptySlotForm())

const slotRules = {
  dateFrom: [{ required: true, message: '请选择开始日期', trigger: 'change' }],
  dateTo: [{ required: true, message: '请选择结束日期', trigger: 'change' }],
  templates: [
    {
      validator: (_rule, value, callback) => {
        if (!Array.isArray(value) || value.length === 0) {
          callback(new Error('请至少添加一个时段模板'))
          return
        }
        for (const template of value) {
          if (!template.startTime || !template.endTime) {
            callback(new Error('每个时段都要填写开始与结束时间'))
            return
          }
          if (String(template.startTime) >= String(template.endTime)) {
            callback(new Error('时段结束时间必须晚于开始时间'))
            return
          }
        }
        callback()
      },
      trigger: 'change'
    }
  ]
}

function emptySlotForm() {
  return {
    storeId: null,
    optometristId: null,
    dateFrom: todayText(),
    dateTo: todayText(),
    templates: [{ startTime: '09:00', endTime: '09:30', capacity: 1 }]
  }
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    rows.value = (await api.store.list()) || []
  } catch (error) {
    failed.value = error?.message || '门店加载失败'
    rows.value = []
  } finally {
    loading.value = false
  }
}

async function openOptometrists(row) {
  currentStore.value = row
  optDrawer.value = true
  optometrists.value = []
  users.value = []
  optFailed.value = ''
  optLoading.value = true
  // 账号列表只用于展示关联状态，失败不阻断验光师档案查看
  api.userAdmin
    .users()
    .then((list) => {
      users.value = list || []
    })
    .catch(() => {
      users.value = []
    })
  try {
    optometrists.value = (await api.optometrist.list({ storeId: row.id })) || []
  } catch (error) {
    optFailed.value = error?.message || '验光师加载失败'
  } finally {
    optLoading.value = false
  }
}

function openLink(row) {
  linkTarget.value = row
  linkUserId.value = row.userId || null
  linkVisible.value = true
}

async function submitLink() {
  if (!linkTarget.value || linkSaving.value) return
  linkSaving.value = true
  try {
    await api.optometrist.linkUser(linkTarget.value.id, linkUserId.value || null)
    ElMessage.success(linkUserId.value ? '已关联登录账号' : '已解除账号关联')
    linkVisible.value = false
    await openOptometrists(currentStore.value)
  } catch (error) {
    ElMessage.error(error?.message || '关联失败')
  } finally {
    linkSaving.value = false
  }
}

async function toggleBusiness(row) {
  if (!row || isPending(row.id)) return
  const next = row.status === 1 ? 0 : 1
  const action = next === 1 ? '恢复营业' : '打烊'
  pending.value.add(row.id)
  try {
    await ElMessageBox.confirm(
      `确认将「${row.name}」设为${action}？${next === 0 ? '打烊后顾客端不能选择该门店。' : ''}`,
      action,
      { type: 'warning', confirmButtonText: action }
    )
  } catch {
    pending.value.delete(row.id)
    return
  }
  try {
    await api.store.status(row.id, next)
    ElMessage.success(`门店已${action}`)
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  } finally {
    pending.value.delete(row.id)
  }
}

function openSlot(optometrist) {
  Object.assign(slotForm, emptySlotForm(), {
    storeId: currentStore.value?.id ?? null,
    optometristId: optometrist.id,
    dateFrom: todayText(),
    dateTo: todayText()
  })
  slotTarget.value = optometrist
  slotVisible.value = true
}

function addTemplate() {
  slotForm.templates.push({ startTime: '10:00', endTime: '10:30', capacity: 1 })
}

async function removeTemplate(index) {
  if (slotForm.templates.length <= 1) {
    ElMessage.warning('至少保留一个时段模板')
    return
  }
  const template = slotForm.templates[index]
  try {
    await ElMessageBox.confirm(
      `确认删除时段「${template?.startTime || '—'} ~ ${template?.endTime || '—'}」？`,
      '删除时段',
      { type: 'warning', confirmButtonText: '删除' }
    )
  } catch {
    return
  }
  slotForm.templates.splice(index, 1)
}

async function submitSlotBatch() {
  if (slotSaving.value) return
  const form = slotFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  if (slotForm.dateFrom > slotForm.dateTo) {
    ElMessage.warning('开始日期不能晚于结束日期')
    return
  }
  slotSaving.value = true
  try {
    // 后端 SlotBatchDTO 是「日期区间 + 时段模板列表」，不是单个 workDate/interval，
    // 每个模板会在区间内每天生成一个号源。
    const result = await api.store.slotBatch({
      storeId: slotForm.storeId,
      optometristId: slotForm.optometristId,
      dateFrom: slotForm.dateFrom,
      dateTo: slotForm.dateTo,
      templates: slotForm.templates.map((template) => ({
        startTime: template.startTime,
        endTime: template.endTime,
        capacity: Number(template.capacity) || 1
      }))
    })
    const created = result?.created ?? 0
    const skipped = result?.skipped ?? 0
    ElMessage.success(`号源已生成：新增 ${created} 个，跳过重复 ${skipped} 个`)
    slotVisible.value = false
  } catch (error) {
    ElMessage.error(error?.message || '号源生成失败')
  } finally {
    slotSaving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" @click="openStore()">新增门店</el-button>
      </div>
    </div>

    <div class="admin-panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <el-table
        v-else
        v-loading="loading"
        :data="rows"
        row-key="id"
        empty-text="暂无门店"
      >
        <el-table-column label="门店" min-width="200">
          <template #default="{ row }">
            <b>{{ row.name }}</b>
            <div class="admin-sub">{{ row.city || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="address" label="地址" min-width="220">
          <template #default="{ row }">{{ row.address || '—' }}</template>
        </el-table-column>
        <el-table-column label="电话" width="140">
          <template #default="{ row }">
            <span class="ml-num">{{ row.phone || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="营业时间" width="140">
          <template #default="{ row }">{{ row.businessHours || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="92">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ storeStatus(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="330" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openOptometrists(row)">验光师</el-button>
            <el-button link type="primary" size="small" @click="openStore(row)">编辑</el-button>
            <el-button
              link
              :type="row.status === 1 ? 'danger' : 'success'"
              size="small"
              :loading="isPending(row.id)"
              @click="toggleBusiness(row)"
            >
              {{ row.status === 1 ? '打烊' : '恢复营业' }}
            </el-button>
            <el-button
              v-if="row.status === 1"
              link
              type="danger"
              size="small"
              :loading="isPending(`disable:${row.id}`)"
              @click="disableStore(row)"
            >
              停用
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <StoreEditor ref="storeEditor" @saved="load" />

    <el-drawer
      v-model="optDrawer"
      :title="`验光师 · ${currentStore?.name || ''}`"
      size="640px"
    >
      <StateBlock v-if="optLoading" state="loading" />
      <StateBlock v-else-if="optFailed" state="error" :desc="optFailed">
        <el-button size="small" @click="openOptometrists(currentStore)">重试</el-button>
      </StateBlock>
      <template v-else>
        <div class="drawer-toolbar">
          <span class="admin-muted">
            {{ currentStore?.name }} · 验光师 <span class="ml-num">{{ optometrists.length }}</span> 人
          </span>
          <el-button size="small" type="primary" @click="openOptometrist()">新增验光师</el-button>
        </div>
        <el-table :data="optometrists" size="small" empty-text="暂无验光师">
          <el-table-column prop="name" label="姓名" width="90" />
          <el-table-column prop="title" label="职称" width="120">
            <template #default="{ row }">{{ row.title || '—' }}</template>
          </el-table-column>
          <el-table-column prop="years" label="从业年限" width="90">
            <template #default="{ row }">{{ row.years != null ? `${row.years} 年` : '—' }}</template>
          </el-table-column>
          <el-table-column prop="tags" label="擅长方向" min-width="140">
            <template #default="{ row }">{{ row.tags || '—' }}</template>
          </el-table-column>
          <el-table-column label="手机号" width="130">
            <template #default="{ row }">
              <span class="ml-num">{{ row.phone || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="登录账号" min-width="150">
            <template #default="{ row }">
              <span v-if="row.userId">{{ accountName(row.userId) }}</span>
              <span v-else class="admin-muted">未关联</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="80">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 1 ? '在岗' : '离岗' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="250" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openOptometrist(row)">编辑</el-button>
              <el-button link type="primary" size="small" @click="openSlot(row)">生成号源</el-button>
              <el-button link type="primary" size="small" @click="openLink(row)">关联账号</el-button>
              <el-button
                link
                :type="row.status === 1 ? 'danger' : 'success'"
                size="small"
                :loading="isPending(`opt:${row.id}`)"
                @click="toggleOptometrist(row)"
              >
                {{ row.status === 1 ? '停用' : '启用' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-drawer>

    <el-dialog v-model="linkVisible" title="关联登录账号" width="480px" destroy-on-close>
      <el-alert
        v-if="linkTarget"
        :closable="false"
        type="info"
        show-icon
        :title="`验光师：${linkTarget.name || ''}`"
        description="只能关联本门店、启用中、非顾客且具备验光师岗位的员工账号；留空保存表示解除关联。"
        style="margin-bottom: 14px"
      />
      <el-select
        v-model="linkUserId"
        clearable
        filterable
        placeholder="选择员工账号"
        style="width: 100%"
      >
        <el-option
          v-for="user in optometryAccounts"
          :key="user.id"
          :label="`${user.realName || user.username}（${user.username}）`"
          :value="user.id"
        />
      </el-select>
      <div v-if="!optometryAccounts.length" class="admin-muted" style="margin-top: 10px">
        本门店暂无可关联账号，请先在「账号管理」中创建并分配验光师岗位。
      </div>
      <template #footer>
        <el-button @click="linkVisible = false">取消</el-button>
        <el-button type="primary" :loading="linkSaving" @click="submitLink">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="optFormVisible"
      :title="optForm.id ? '编辑验光师' : '新增验光师'"
      width="560px"
      destroy-on-close
    >
      <el-form ref="optFormRef" :model="optForm" :rules="optRules" label-width="90px">
        <el-form-item label="姓名" prop="name">
          <el-input v-model="optForm.name" maxlength="64" />
        </el-form-item>
        <el-form-item label="职称" prop="title">
          <el-input v-model="optForm.title" maxlength="64" placeholder="如 高级验光师" />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="optForm.phone" maxlength="32" placeholder="编辑时留空表示不修改" />
        </el-form-item>
        <el-form-item label="证件号">
          <el-input v-model="optForm.certNo" maxlength="64" placeholder="编辑时留空表示不修改" />
        </el-form-item>
        <el-form-item label="从业年限">
          <el-input-number v-model="optForm.years" :min="0" :max="80" :precision="0" style="width: 100%" />
        </el-form-item>
        <el-form-item label="擅长方向">
          <el-input v-model="optForm.tags" maxlength="255" placeholder="逗号分隔，如 青少年近视防控,渐进多焦点" />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="optForm.intro" type="textarea" :rows="2" maxlength="500" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="optForm.status" :active-value="1" :inactive-value="0" active-text="在岗" inactive-text="离岗" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="optFormVisible = false">取消</el-button>
        <el-button type="primary" :loading="optFormSaving" @click="submitOptometrist">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="slotVisible" title="批量生成号源" width="600px" destroy-on-close>
      <el-alert
        v-if="slotTarget"
        :closable="false"
        type="info"
        show-icon
        :title="`门店：${currentStore?.name || ''} · 验光师：${slotTarget.name || ''}`"
        description="每个时段模板在日期区间内每天生成一个号源，重复时段自动跳过。"
        style="margin-bottom: 14px"
      />
      <el-form ref="slotFormRef" :model="slotForm" :rules="slotRules" label-width="92px">
        <el-form-item label="开始日期" prop="dateFrom">
          <el-date-picker
            v-model="slotForm.dateFrom"
            type="date"
            value-format="YYYY-MM-DD"
            :clearable="false"
          />
        </el-form-item>
        <el-form-item label="结束日期" prop="dateTo">
          <el-date-picker
            v-model="slotForm.dateTo"
            type="date"
            value-format="YYYY-MM-DD"
            :clearable="false"
          />
        </el-form-item>
        <el-form-item label="时段模板" prop="templates">
          <div class="template-list">
            <div v-for="(template, index) in slotForm.templates" :key="index" class="template-row">
              <el-time-picker
                v-model="template.startTime"
                format="HH:mm"
                value-format="HH:mm"
                :clearable="false"
                placeholder="开始"
                style="width: 120px"
              />
              <span class="admin-muted">至</span>
              <el-time-picker
                v-model="template.endTime"
                format="HH:mm"
                value-format="HH:mm"
                :clearable="false"
                placeholder="结束"
                style="width: 120px"
              />
              <el-input-number
                v-model="template.capacity"
                :min="1"
                :max="20"
                :precision="0"
                controls-position="right"
                style="width: 110px"
              />
              <span class="admin-muted capacity-label">人/时段</span>
              <el-button link type="danger" @click="removeTemplate(index)">删除</el-button>
            </div>
            <el-button size="small" plain @click="addTemplate">添加时段</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="slotVisible = false">取消</el-button>
        <el-button type="primary" :loading="slotSaving" @click="submitSlotBatch">生成号源</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.drawer-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--ml-gap-3);
}

.template-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.template-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.capacity-label {
  font-size: var(--ml-fs-xs);
}
</style>
