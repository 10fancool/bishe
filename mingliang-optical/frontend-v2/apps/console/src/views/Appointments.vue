<script setup>
/**
 * 预约管理：按日期筛选 + 到店核销 / 取消 / 改期。
 * 改期必须选「原门店、原验光师」的可用号源，最终由后端
 * AppointmentRescheduleDTO 校验 slotId，前端只负责把号源余量说清楚。
 */
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ConsoleShell from '@/components/ConsoleShell.vue'
import HandoffLink from '@/components/HandoffLink.vue'
import { APPOINTMENT_STATUS, appointmentStatus, dateText, todayText } from '@ml/shared'
import { useClock } from '@ml/ui'
import { slotStarted, pastCalendarDay } from '@ml/shared'
import { api, session, hasAnyRole } from '@/session'
import { canSeeNav } from '@/nav'
import { timeText } from '@/utils'

const APPOINTMENT_TONE = {
  BOOKED: 'warning',
  ARRIVED: 'success',
  FINISHED: 'success',
  CANCELLED: 'info',
  NO_SHOW: 'info'
}

const PAGE_SIZE = 10
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(true)
const failed = ref('')
const date = ref(todayText())
const now = useClock(10000)
const today = computed(() => todayText(0, now.value))
const canManage = computed(() => hasAnyRole(['SALES', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']))
const route = useRoute()
const status = ref(typeof route.query.status === 'string' ? route.query.status : '')
const appointmentNo = ref('')
const canOpenExam = computed(() => hasAnyRole(['OPTOMETRY']) && canSeeNav('/optometry', session.user?.menus))

const members = ref([])
const optometrists = ref([])
const lookupLoading = ref(false)
const lookupFailed = ref('')

const checkinLoadingId = ref(null)
const cancelLoadingId = ref(null)

const rescheduleVisible = ref(false)
const rescheduleRow = ref(null)
const rescheduleFormRef = ref(null)
const rescheduleForm = ref({ date: todayText(), slotId: null, reason: '' })
const rescheduleLoading = ref(false)
const rescheduleRules = {
  slotId: [{ required: true, message: '请选择新的号源', trigger: ['change', 'blur'] }]
}
const slots = ref([])
const slotLoading = ref(false)
const slotFailed = ref('')

const memberMap = computed(() => {
  const map = {}
  for (const item of members.value) map[item.id] = item
  return map
})

const optometristMap = computed(() => {
  const map = {}
  for (const item of optometrists.value) map[item.id] = item
  return map
})

function canStartExam(row) {
  return canOpenExam.value && optometristMap.value[row.optometristId]?.userId === session.user?.userId
}

function memberLabel(id) {
  const item = memberMap.value[id]
  return item ? `${item.name}（${item.phone || '—'}）` : `#${id}`
}

function optometristLabel(id) {
  return optometristMap.value[id]?.name || `#${id}`
}

function statusType(code) {
  return APPOINTMENT_TONE[code] || 'info'
}

function slotRemain(slot) {
  return (slot.capacity ?? 0) - (slot.booked ?? 0)
}

let loadSeq = 0
async function load() {
  const seq = ++loadSeq
  loading.value = true
  failed.value = ''
  try {
    const params = { page: page.value, size: PAGE_SIZE }
    if (date.value) params.date = date.value
    if (status.value) params.status = status.value
    if (appointmentNo.value.trim()) params.appointmentNo = appointmentNo.value.trim()
    const data = await api.appointment.list(params)
    if (seq !== loadSeq) return
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total ?? rows.value.length)
  } catch (e) {
    if (seq === loadSeq) failed.value = e.message
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

/** 筛选变化回到第一页再加载 */
function onFilterChange() {
  page.value = 1
  load()
}

async function loadLookups() {
  lookupLoading.value = true
  lookupFailed.value = ''
  const errors = []
  try {
    members.value = (await api.member.list()) || []
  } catch (e) {
    errors.push(`会员：${e.message}`)
  }
  const storeId = session.user?.storeId
  if (storeId !== null && storeId !== undefined) {
    try {
      optometrists.value = (await api.store.optometrists(storeId)) || []
    } catch (e) {
      errors.push(`验光师：${e.message}`)
    }
  }
  lookupFailed.value = errors.join('；')
  lookupLoading.value = false
}

watch(() => [route.query.appointmentNo, route.query.status], ([number, nextStatus]) => {
  appointmentNo.value = typeof number === 'string' ? number : ''
  status.value = typeof nextStatus === 'string' ? nextStatus : ''
  onFilterChange()
}, { immediate: true })
onMounted(loadLookups)

async function checkin(row) {
  if (!canManage.value || checkinLoadingId.value || cancelLoadingId.value) return
  if (row.appointDate !== todayText()) return ElMessage.warning('仅预约当天可签到')
  checkinLoadingId.value = row.id
  try {
    await ElMessageBox.confirm(
      `确认为预约 ${row.appointmentNo} 办理到店核销？核销后预约状态变为「已到店」。`,
      '到店核销',
      { type: 'info', confirmButtonText: '确认核销', cancelButtonText: '返回' }
    )
  } catch {
    checkinLoadingId.value = null
    return
  }
  try {
    await api.appointment.checkin(row.id)
    ElMessage.success(`预约 ${row.appointmentNo} 已签到，验光师可在「待验光顾客」接诊`)
    if (status.value === 'BOOKED') {
      status.value = ''
      appointmentNo.value = row.appointmentNo
      page.value = 1
    }
    await load()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await load()
  } finally {
    checkinLoadingId.value = null
  }
}

async function finish(row) {
  if (!canManage.value || checkinLoadingId.value || cancelLoadingId.value) return
  checkinLoadingId.value = row.id
  try {
    await ElMessageBox.confirm(
      `确认预约 ${row.appointmentNo} 已就诊完成？`,
      '完成就诊',
      { type: 'info', confirmButtonText: '确认完成', cancelButtonText: '返回' }
    )
  } catch {
    checkinLoadingId.value = null
    return
  }
  try {
    await api.appointment.finish(row.id)
    ElMessage.success(`预约 ${row.appointmentNo} 已完成`)
    await load()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await load()
  } finally {
    checkinLoadingId.value = null
  }
}

async function markNoShow(row) {
  if (!canManage.value || checkinLoadingId.value || cancelLoadingId.value) return
  checkinLoadingId.value = row.id
  try {
    await ElMessageBox.confirm(
      `确认预约 ${row.appointmentNo} 未到店？标记后不再占用待就诊列表。`,
      '标记未到店',
      { type: 'warning', confirmButtonText: '确认未到店', cancelButtonText: '返回' }
    )
  } catch {
    checkinLoadingId.value = null
    return
  }
  try {
    await api.appointment.noShow(row.id)
    ElMessage.success(`预约 ${row.appointmentNo} 已标记未到店`)
    await load()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await load()
  } finally {
    checkinLoadingId.value = null
  }
}

async function cancel(row) {
  if (!canManage.value || checkinLoadingId.value || cancelLoadingId.value) return
  cancelLoadingId.value = row.id
  try {
    await ElMessageBox.confirm(
      `确认取消预约 ${row.appointmentNo}？取消后释放号源。`,
      '取消预约',
      { type: 'warning', confirmButtonText: '确认取消', cancelButtonText: '返回' }
    )
  } catch {
    cancelLoadingId.value = null
    return
  }
  try {
    await api.appointment.cancel(row.id, row.memberId)
    ElMessage.success('预约已取消，号源已释放')
    await load()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await load()
  } finally {
    cancelLoadingId.value = null
  }
}

function openReschedule(row) {
  rescheduleRow.value = row
  rescheduleForm.value = {
    date: row.appointDate || todayText(),
    slotId: null,
    reason: ''
  }
  rescheduleVisible.value = true
  slots.value = []
  slotFailed.value = ''
  loadSlots()
  nextTick(() => rescheduleFormRef.value?.clearValidate())
}

let slotSeq = 0
async function loadSlots() {
  const seq = ++slotSeq
  if (!rescheduleRow.value) return
  slotLoading.value = true
  slotFailed.value = ''
  slots.value = []
  try {
    const list = (await api.store.slots(rescheduleRow.value.optometristId, rescheduleForm.value.date)) || []
    // 同一个号源不能「改期到自己」，后端会拒绝，这里直接不展示
    if (seq !== slotSeq) return
    slots.value = list.filter(
      (slot) => slot.status === 1 && !slotStarted(rescheduleForm.value.date, slot.startTime) && slot.id !== rescheduleRow.value.slotId
    )
  } catch (e) {
    slotFailed.value = e.message
  } finally {
    if (seq === slotSeq) slotLoading.value = false
  }
}

function onSlotDateChange() {
  rescheduleForm.value.slotId = null
  loadSlots()
}

async function confirmReschedule() {
  if (!rescheduleFormRef.value) return
  try {
    await rescheduleFormRef.value.validate()
  } catch {
    return
  }
  if (rescheduleLoading.value || !canManage.value) return
  rescheduleLoading.value = true
  try {
    await api.appointment.reschedule(rescheduleRow.value.id, {
      slotId: rescheduleForm.value.slotId,
      reason: rescheduleForm.value.reason.trim() || null
    })
    ElMessage.success('改期成功，号源已重新占用')
    rescheduleVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await load()
  } finally {
    rescheduleLoading.value = false
  }
}
</script>

<template>
  <ConsoleShell title="预约管理">
    <template #actions>
      <el-input v-model="appointmentNo" placeholder="预约号" clearable style="width: 180px"
        @clear="onFilterChange" @keyup.enter="onFilterChange" />
      <el-date-picker
        v-model="date"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="选择日期"
        :clearable="false"
        style="width: 160px"
        @change="onFilterChange"
      />
      <el-select v-model="status" placeholder="全部状态" clearable style="width: 140px" @change="onFilterChange">
        <el-option v-for="(label, code) in APPOINTMENT_STATUS" :key="code" :label="label" :value="code" />
      </el-select>
      <el-button :loading="loading" @click="load">刷新</el-button>
      <el-button @click="loadLookups" :loading="lookupLoading">刷新会员/验光师</el-button>
    </template>

    <div class="ml-page">
      <p v-if="lookupFailed" class="inline-error">
        {{ lookupFailed }} · 列表以编号显示
        <el-button link type="primary" @click="loadLookups">重试</el-button>
      </p>

      <section class="panel">
        <div class="panel-head">
          <h2>{{ date }} 预约</h2>
        </div>

        <StateBlock v-if="loading" state="loading" />
        <StateBlock v-else-if="failed" state="error" :desc="failed">
          <el-button size="small" @click="load">重试</el-button>
        </StateBlock>
        <StateBlock v-else-if="rows.length === 0" title="没有找到预约" desc="请核对预约号、日期和状态" />

        <template v-else>
          <el-table :data="rows" size="small">
          <el-table-column prop="appointmentNo" label="预约号" min-width="150" />
          <el-table-column label="会员" min-width="160">
            <template #default="{ row }">{{ memberLabel(row.memberId) }}</template>
          </el-table-column>
          <el-table-column label="验光师" width="110">
            <template #default="{ row }">{{ optometristLabel(row.optometristId) }}</template>
          </el-table-column>
          <el-table-column label="日期" width="110">
            <template #default="{ row }"><span class="ml-num">{{ dateText(row.appointDate) }}</span></template>
          </el-table-column>
          <el-table-column label="时段" width="90">
            <template #default="{ row }"><span class="ml-num">{{ timeText(row.startTime) }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="statusType(row.status)">{{ appointmentStatus(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="canManage" label="操作" width="250">
            <template #default="{ row }">
              <template v-if="row.status === 'BOOKED'">
                <el-button
                  link
                  size="small"
                  type="primary"
                  :loading="checkinLoadingId === row.id"
                  :disabled="row.appointDate !== today || !!cancelLoadingId"
                  :title="row.appointDate !== today ? '仅预约当天可签到' : ''"
                  @click="checkin(row)"
                >
                  {{ row.appointDate === today ? '到店签到' : '仅当日签到' }}
                </el-button>
                <el-button link size="small" @click="openReschedule(row)">改期</el-button>
                <el-button link size="small" type="warning" @click="markNoShow(row)">未到店</el-button>
                <el-button
                  link
                  size="small"
                  type="danger"
                  :loading="cancelLoadingId === row.id"
                  @click="cancel(row)"
                >
                  取消
                </el-button>
              </template>
              <template v-else-if="row.status === 'ARRIVED'">
                <HandoffLink v-if="row.appointDate === today" :to="{ path: '/optometry', query: { appointmentNo: row.appointmentNo } }"
                  :can-open="canStartExam(row)" label="打开验光预约" copy-label="复制验光链接" />
                <el-button
                  link
                  size="small"
                  type="primary"
                  :loading="checkinLoadingId === row.id"
                  @click="finish(row)"
                >
                  完成就诊
                </el-button>
                <el-button link size="small" type="warning" @click="markNoShow(row)">未到店</el-button>
              </template>
              <span v-else class="muted">—</span>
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
      </template>
      </section>
    </div>

    <!-- 改期 -->
    <el-dialog v-model="rescheduleVisible" title="预约改期" width="560" align-center>
      <p class="dlg-hint">
        预约 <span class="ml-num">{{ rescheduleRow?.appointmentNo }}</span> ·
        验光师 {{ optometristLabel(rescheduleRow?.optometristId) }} ·
        只能选择该验光师的号源。
      </p>

      <el-form ref="rescheduleFormRef" :model="rescheduleForm" :rules="rescheduleRules" label-position="top">
        <el-form-item label="新日期">
          <el-date-picker
            v-model="rescheduleForm.date" :disabled-date="pastCalendarDay"
            type="date"
            value-format="YYYY-MM-DD"
            :clearable="false"
            style="width: 100%"
            @change="onSlotDateChange"
          />
        </el-form-item>

        <el-form-item label="新号源" prop="slotId">
          <div v-if="slotLoading" class="slot-state">
            <el-button link :loading="true">正在获取号源…</el-button>
          </div>
          <div v-else-if="slotFailed" class="inline-error">
            号源加载失败：{{ slotFailed }}
            <el-button link type="primary" @click="loadSlots">重试</el-button>
          </div>
          <el-radio-group v-else-if="slots.length" v-model="rescheduleForm.slotId" class="slot-group">
            <el-radio-button
              v-for="slot in slots"
              :key="slot.id"
              :value="slot.id"
              :disabled="slotRemain(slot) <= 0"
            >
              {{ timeText(slot.startTime) }}（余 {{ Math.max(slotRemain(slot), 0) }}）
            </el-radio-button>
          </el-radio-group>
          <p v-else class="muted">该日期没有可用号源，请换一天</p>
        </el-form-item>

        <el-form-item label="改期原因">
          <el-input v-model="rescheduleForm.reason" placeholder="例如：顾客临时有事，电话改期" maxlength="100" />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="rescheduleVisible = false">取消</el-button>
        <el-button type="primary" :loading="rescheduleLoading" @click="confirmReschedule">确认改期</el-button>
      </template>
    </el-dialog>
  </ConsoleShell>
</template>

<style scoped>
.slot-group {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.slot-state {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}
</style>
