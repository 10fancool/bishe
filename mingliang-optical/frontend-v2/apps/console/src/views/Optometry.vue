<script setup>
/**
 * 验光建档：会员搜索 → OD/OS 双眼表单 → 草稿/提交 → 质控结果 → 历史处方。
 *
 * 几个和后端约定绑死的点：
 * · 柱镜统一按负柱镜录入，正柱镜由后端 PrescriptionNormalizer 换算；
 * · 轴位必须 0-180 的整数，交 el-form 规则校验，不在提交函数里手写 if；
 * · 提交后返回的 reviewStatus=PENDING 表示高风险已进店长复核队列，此状态不能下单。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ExamHistory from '@/components/ExamHistory.vue'
import OptometryQcPanel from '@/components/OptometryQcPanel.vue'
import PrescriptionDetailDrawer from '@/components/PrescriptionDetailDrawer.vue'
import OptometryDrafts from '@/components/OptometryDrafts.vue'
import { useUnsavedChanges } from '@ml/ui/useUnsavedChanges.js'
import ConsoleShell from '@/components/ConsoleShell.vue'
import {
  EXAM_TYPES,
  todayText
} from '@ml/shared'
import { api, session, hasAnyRole } from '@/session'

/* ------------------------------------------------------------------ 表单 */
function blankForm() {
  return {
    draftId: null,
    version: null,
    memberId: null,
    examDate: todayText(),
    examType: 'COMPUTER',
    odSph: null,
    odCyl: null,
    odAxis: null,
    odAdd: null,
    odVa: '',
    osSph: null,
    osCyl: null,
    osAxis: null,
    osAdd: null,
    osVa: '',
    pd: null,
    pdOd: null,
    pdOs: null,
    phOd: null,
    phOs: null,
    iopOd: null,
    iopOs: null,
    remark: ''
  }
}

const correction = ref(null)
const reason = ref('')
const formRef = ref(null)
const form = ref(blankForm())
const route = useRoute()
const { markSaved, confirmDiscard } = useUnsavedChanges(
  () => [form.value, correction.value?.id, reason.value],
  () => ElMessageBox.confirm('当前验光单有未保存的修改，确认放弃吗？', '未保存的验光单', { type: 'warning' })
)
const member = ref(null)
const memberOptions = ref([])
const memberLoading = ref(false)
const memberFailed = ref('')
let searchSeq = 0

const saving = ref(false)
const submitting = ref(false)
const qcResult = ref(null)

/** 轴位校验：允许空（无散光时可不填），非空则必须是 0-180 整数；填了柱镜就必须填轴位 */
function axisRule(eye, label) {
  return {
    trigger: ['blur', 'change'],
    validator: (rule, value, callback) => {
      const cyl = form.value[eye]
      const hasCyl =
        cyl !== null && cyl !== undefined && cyl !== '' && Number(cyl) !== 0
      if (value === null || value === undefined || value === '') {
        return hasCyl ? callback(new Error(`${label}已填柱镜，轴位不能为空`)) : callback()
      }
      const n = Number(value)
      if (!Number.isInteger(n) || n < 0 || n > 180) {
        return callback(new Error(`${label}轴位需为 0-180 的整数`))
      }
      callback()
    }
  }
}

const rules = {
  memberId: [{ required: true, message: '请选择会员', trigger: 'change' }],
  examDate: [{ required: true, message: '请选择验光日期', trigger: 'change' }],
  examType: [{ required: true, message: '请选择验光方式', trigger: 'change' }],
  odSph: [{ required: true, message: '请填写右眼球镜', trigger: ['blur', 'change'] }],
  osSph: [{ required: true, message: '请填写左眼球镜', trigger: ['blur', 'change'] }],
  odAxis: [axisRule('odCyl', '右眼')],
  osAxis: [axisRule('osCyl', '左眼')]
}

function toNumber(value) {
  if (value === null || value === undefined || value === '') return null
  const n = Number(value)
  return Number.isFinite(n) ? n : null
}

function toInt(value) {
  const n = toNumber(value)
  return n === null ? null : Math.round(n)
}

function buildPayload() {
  const f = form.value
  return {
    draftId: f.draftId ?? undefined,
    version: f.version ?? undefined,
    memberId: f.memberId,
    storeId: session.user?.storeId ?? null,
    examDate: f.examDate,
    odSph: toNumber(f.odSph),
    odCyl: toNumber(f.odCyl),
    odAxis: toInt(f.odAxis),
    odAdd: toNumber(f.odAdd),
    odVa: f.odVa?.trim() || null,
    osSph: toNumber(f.osSph),
    osCyl: toNumber(f.osCyl),
    osAxis: toInt(f.osAxis),
    osAdd: toNumber(f.osAdd),
    osVa: f.osVa?.trim() || null,
    pd: toNumber(f.pd),
    pdOd: toNumber(f.pdOd),
    pdOs: toNumber(f.pdOs),
    phOd: toNumber(f.phOd),
    phOs: toNumber(f.phOs),
    iopOd: toNumber(f.iopOd),
    iopOs: toNumber(f.iopOs),
    examType: f.examType,
    remark: f.remark?.trim() || null
  }
}

async function validateForm() {
  if (!formRef.value) return false
  try {
    await formRef.value.validate()
    return true
  } catch {
    return false
  }
}

/* ------------------------------------------------------------------ 会员 */
async function searchMembers(keyword) {
  const seq = ++searchSeq
  memberLoading.value = true
  memberFailed.value = ''
  try {
    const list = (await api.member.list(keyword?.trim() || undefined)) || []
    if (seq !== searchSeq) return
    const selected = member.value
    // 选中项不在新的搜索结果里时保留它，避免远程搜索把已选会员「搜丢」
    memberOptions.value =
      selected && !list.some((item) => item.id === selected.id) ? [selected, ...list] : list
  } catch (e) {
    if (seq !== searchSeq) return
    memberFailed.value = e.message
  } finally {
    if (seq === searchSeq) memberLoading.value = false
  }
}

async function ensureMember(memberId) {
  const seq = ++memberSeq
  if (member.value?.id !== memberId) {
    member.value = null
    clearHistory()
  }
  if (!memberId) {
    member.value = null
    return
  }
  const cached = memberOptions.value.find((item) => item.id === memberId)
  if (cached) {
    member.value = cached
    return
  }
  memberLoading.value = true
  try {
    const data = await api.member.detail(memberId)
    if (seq !== memberSeq) return
    member.value = data
    memberOptions.value = [data, ...memberOptions.value]
  } catch (e) {
    if (seq !== memberSeq) return
    member.value = { id: memberId, name: `会员 #${memberId}`, phone: '', level: '', points: 0 }
    ElMessage.warning(`会员信息加载失败：${e.message}`)
  } finally {
    memberLoading.value = false
  }
}

async function onMemberChange(memberId) {
  await ensureMember(memberId)
  if (memberId) await loadHistory(memberId, 1)
}

/* ------------------------------------------------------------------ 历史处方 */
const history = ref([])
const historyLoading = ref(false)
const historyFailed = ref('')
const historyPage = ref(1)
const HISTORY_SIZE = 10
const historyTotal = ref(0)
const trendEye = ref('od')
let memberSeq = 0, historySeq = 0

function clearHistory() {
  historySeq++
  history.value = []
  historyLoading.value = false
  historyFailed.value = ''
  historyPage.value = 1
  historyTotal.value = 0
  trendEye.value = 'od'
}

async function loadHistory(memberId, nextPage = historyPage.value) {
  if (!memberId || memberId !== member.value?.id) return
  const seq = ++historySeq
  historyPage.value = nextPage
  historyLoading.value = true
  historyFailed.value = ''
  try {
    const data = await api.optometry.byMember(memberId, historyPage.value, HISTORY_SIZE)
    if (seq !== historySeq) return
    history.value = Array.isArray(data) ? data : data?.list || []
    historyTotal.value = Number(data?.total || history.value.length)
  } catch (e) {
    if (seq !== historySeq) return
    historyFailed.value = e.message
    history.value = []
    historyTotal.value = 0
  } finally {
    if (seq === historySeq) historyLoading.value = false
  }
}

/* ------------------------------------------------------------------ 草稿 */
const drafts = ref([])
const draftsLoading = ref(false)
const draftsFailed = ref('')
const draftBusyId = ref(null)

async function loadDrafts() {
  draftsLoading.value = true
  draftsFailed.value = ''
  try {
    drafts.value = (await api.optometry.myDrafts()) || []
  } catch (e) {
    draftsFailed.value = e.message
  } finally {
    draftsLoading.value = false
  }
}

function fillFormFromRecord(record) {
  form.value = {
    ...blankForm(),
    memberId: record.memberId,
    examDate: record.examDate || todayText(),
    examType: record.examType || 'COMPUTER',
    odSph: record.odSph,
    odCyl: record.odCyl,
    odAxis: record.odAxis,
    odAdd: record.odAdd,
    odVa: record.odVa || '',
    osSph: record.osSph,
    osCyl: record.osCyl,
    osAxis: record.osAxis,
    osAdd: record.osAdd,
    osVa: record.osVa || '',
    pd: record.pd,
    pdOd: record.pdOd,
    pdOs: record.pdOs,
    phOd: record.phOd,
    phOs: record.phOs,
    iopOd: record.iopOd,
    iopOs: record.iopOs,
    remark: record.remark || '',
    draftId: record.id,
    version: record.version
  }
}

async function startCorrection(row) {
  if (saving.value || submitting.value) return
  try {
    await ElMessageBox.confirm('将载入原处方替换当前编辑内容。提交后新增版本，历史记录和原订单保持不变。', '更正处方', { confirmButtonText: '载入处方' })
  } catch { return }
  fillFormFromRecord(row)
  form.value.draftId = form.value.version = null
  correction.value = row
  reason.value = ''
  qcResult.value = null
  detailVisible.value = false
  formRef.value?.clearValidate()
  formRef.value?.$el.scrollIntoView({ block: 'center' })
}

async function resumeDraft(row) {
  if (saving.value || submitting.value || draftBusyId.value) return
  if (!(await confirmDiscard())) return
  correction.value = null
  fillFormFromRecord(row)
  markSaved()
  qcResult.value = null
  formRef.value?.clearValidate()
  await ensureMember(row.memberId)
  await loadHistory(row.memberId)
  ElMessage.info(`已载入草稿 ${row.recordNo || `#${row.id}`}，修改后请保存或提交`)
}

async function submitDraftRow(row) {
  if (draftBusyId.value || saving.value || submitting.value) return
  draftBusyId.value = row.id
  try {
    await ElMessageBox.confirm(
      `确认提交草稿 ${row.recordNo || `#${row.id}`}？提交后将进入质控与复核流程。`,
      '提交草稿',
      { type: 'warning', confirmButtonText: '提交', cancelButtonText: '取消' }
    )
  } catch {
    draftBusyId.value = null
    return
  }
  try {
    const data = await api.optometry.submitDraft(row.id, row.version)
    qcResult.value = data
    ElMessage.success('草稿已提交')
    if (form.value.draftId === row.id) {
      form.value.draftId = null
      form.value.version = null
    }
    await loadDrafts()
    if (data?.memberId) await loadHistory(data.memberId)
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await loadDrafts()
  } finally {
    draftBusyId.value = null
  }
}

async function discardDraftRow(row) {
  if (draftBusyId.value || saving.value || submitting.value) return
  draftBusyId.value = row.id
  try {
    await ElMessageBox.confirm(
      `确认丢弃草稿 ${row.recordNo || `#${row.id}`}？丢弃后不可恢复。`,
      '丢弃草稿',
      { type: 'warning', confirmButtonText: '丢弃', cancelButtonText: '取消' }
    )
  } catch {
    draftBusyId.value = null
    return
  }
  try {
    await api.optometry.discardDraft(row.id)
    ElMessage.success('草稿已丢弃')
    if (form.value.draftId === row.id) resetForm()
    await loadDrafts()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await loadDrafts()
  } finally {
    draftBusyId.value = null
  }
}

/* ------------------------------------------------------------------ 保存 / 提交 */
async function saveDraft() {
  if (correction.value || saving.value || submitting.value) return
  if (!(await validateForm())) return
  if (saving.value || submitting.value) return
  saving.value = true
  try {
    const data = await api.optometry.saveDraft(buildPayload())
    form.value.draftId = data.id
    form.value.version = data.version
    markSaved()
    ElMessage.success(`草稿已保存（版本 ${data.version}），可稍后继续编辑`)
    await loadDrafts()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await Promise.all([loadDrafts(), loadHistory(form.value.memberId)])
  } finally {
    saving.value = false
  }
}

async function submitForm() {
  if (!(await validateForm())) return
  if (saving.value || submitting.value || draftBusyId.value) return
  if (correction.value && !reason.value.trim()) return ElMessage.warning('请填写更正原因')
  submitting.value = true
  try {
    let data
    if (correction.value) {
      const source = correction.value
      data = await api.optometry.correct(source.id, { ...buildPayload(), storeId: source.storeId, memberId: source.memberId }, reason.value.trim())
      correction.value = null
      reason.value = ''
    } else if (form.value.draftId) {
      // 先保存再提交：提交草稿接口只认 id+version，不保存会把页面上的修改丢掉
      const saved = await api.optometry.saveDraft(buildPayload())
      form.value.version = saved.version
      data = await api.optometry.submitDraft(saved.id, saved.version)
    } else {
      data = await api.optometry.create(buildPayload())
    }
    qcResult.value = data
    form.value.draftId = null
    form.value.version = null
    markSaved()
    ElMessage.success(`验光单 ${data.recordNo || ''} 已提交`)
    await loadDrafts()
    if (data?.memberId) {
      await ensureMember(data.memberId)
      await loadHistory(data.memberId)
    }
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await Promise.all([loadDrafts(), loadHistory(form.value.memberId)])
  } finally {
    submitting.value = false
  }
}

function resetForm() {
  correction.value = null
  reason.value = ""
  form.value = blankForm()
  markSaved()
  memberSeq++
  member.value = null
  clearHistory()
  qcResult.value = null
  formRef.value?.clearValidate()
}

/* ------------------------------------------------------------------ 只读详情 */
const detailVisible = ref(false)
const detailRecord = ref(null)
const detailLoading = ref(false)
const detailFailed = ref('')
const detailNo = ref(null)

async function openRecord(row) {
  detailVisible.value = true
  detailNo.value = row.id
  detailLoading.value = true
  detailFailed.value = ''
  detailRecord.value = null
  try {
    detailRecord.value = await api.optometry.detail(row.id)
  } catch (e) {
    detailFailed.value = e.message
  } finally {
    detailLoading.value = false
  }
}

const showVisits = hasAnyRole(['OPTOMETRY'])
const visits = ref([])
const visitsTotal = ref(0)
const visitsPage = ref(1)
const visitsError = ref('')
const visitsLoading = ref(false)
const visitNumber = computed(() => typeof route.query.appointmentNo === 'string' ? route.query.appointmentNo : '')

let visitsSequence = 0
async function loadVisits() {
  const sequence = ++visitsSequence
  visitsLoading.value = true
  visitsError.value = ''
  try {
    const data = await api.appointment.readyForExam({ page: visitsPage.value, size: 10, appointmentNo: visitNumber.value || undefined })
    if (sequence !== visitsSequence) return
    visits.value = data.list
    visitsTotal.value = data.total
  } catch (e) {
    if (sequence === visitsSequence) visitsError.value = e.message
  } finally {
    if (sequence === visitsSequence) visitsLoading.value = false
  }
}

async function beginVisit(row) {
  if (!(await confirmDiscard())) return
  resetForm()
  form.value.memberId = row.memberId
  await Promise.all([ensureMember(row.memberId), loadHistory(row.memberId)])
  formRef.value?.$el.scrollIntoView({ block: 'center' })
}

watch(visitNumber, () => {
  visitsPage.value = 1
  if (showVisits) loadVisits()
}, { immediate: true })

onMounted(() => {
  searchMembers('')
  loadDrafts()
  if (route.query.queue === 'drafts') document.getElementById('exam-drafts')?.scrollIntoView()
})
</script>

<template>
  <ConsoleShell title="验光建档" subtitle="OD / OS · 负柱镜">
    <template #actions>
      <el-button @click="async () => { if (await confirmDiscard()) resetForm() }">新建验光单</el-button>
    </template>

    <div class="ml-page">
      <section v-if="showVisits" class="panel">
        <div class="panel-head">
          <h2>待验光顾客 <small v-if="visitNumber" class="ml-num">{{ visitNumber }}</small></h2>
          <div class="ml-row">
            <RouterLink v-if="visitNumber" to="/optometry" class="more">查看全部</RouterLink>
            <el-button link @click="loadVisits">刷新</el-button>
          </div>
        </div>
        <StateBlock v-if="visitsError" state="error" :desc="visitsError" />
        <el-table v-else v-loading="visitsLoading" :data="visits" :empty-text="visitNumber ? '该预约未在你的待验光队列中，请确认已签到并由你接诊' : '当前没有已签到的预约'">
          <el-table-column prop="appointmentNo" label="预约号" min-width="135" />
          <el-table-column prop="startTime" label="预约时段" min-width="95" />
          <el-table-column label="操作" width="105">
            <template #default="{ row }"><el-button link type="primary" @click="beginVisit(row)">验光建档</el-button></template>
          </el-table-column>
        </el-table>
        <el-pagination v-if="visitsTotal > 10" v-model:current-page="visitsPage" :page-size="10"
          :total="visitsTotal" layout="prev, pager, next" @current-change="loadVisits" />
      </section>
      <!-- 会员 -->
      <section class="panel">
        <div class="panel-head">
          <h2>1. 选择会员</h2>
        </div>
        <div class="panel-body">
          <div class="member-row">
            <el-select
              v-model="form.memberId" :disabled="!!correction || saving || submitting"
              filterable
              remote
              clearable
              :remote-method="searchMembers"
              :loading="memberLoading"
              placeholder="输入姓名或手机号搜索会员"
              no-data-text="没有匹配的会员"
              style="width: 320px"
              @change="onMemberChange"
              @focus="searchMembers('')"
            >
              <el-option
                v-for="item in memberOptions"
                :key="item.id"
                :label="`${item.name} · ${item.phone || '无手机号'}`"
                :value="item.id"
              >
                <div class="option">
                  <span>{{ item.name }}</span>
                  <span class="option-meta">
                    {{ item.phone || '无手机号' }} · {{ item.level || '普通' }} · {{ item.points ?? 0 }} 分
                  </span>
                </div>
              </el-option>
            </el-select>

            <div v-if="member" class="member-card">
              <div class="member-name">{{ member.name }}</div>
              <div class="member-meta">
                <span>手机：{{ member.phone || '—' }}</span>
                <span>等级：{{ member.level || '普通' }}</span>
                <span>积分：<span class="ml-num">{{ member.points ?? 0 }}</span></span>
              </div>
            </div>
          </div>

          <p v-if="memberFailed" class="inline-error">
            会员列表加载失败：{{ memberFailed }}
            <el-button link type="primary" @click="searchMembers('')">重试</el-button>
          </p>
        </div>
      </section>

      <!-- 历史处方 -->
      <ExamHistory v-if="member" v-model:page="historyPage" v-model:eye="trendEye"
        :history="history" :history-loading="historyLoading" :history-failed="historyFailed"
        :history-total="historyTotal" :page-size="HISTORY_SIZE"
        @retry="loadHistory(member.id)" @page="loadHistory(member.id, $event)" @view="openRecord" />

      <section class="panel">
        <div class="panel-head">
          <h2>{{ form.draftId ? `编辑草稿 #${form.draftId}` : '2. 验光单' }}</h2>
        </div>

        <div class="panel-body">
          <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
            <div class="eye-grid">
              <div class="eye-card">
                <h3>右眼 OD</h3>
                <div class="eye-fields">
                  <el-form-item label="SPH" prop="odSph">
                    <el-input-number v-model="form.odSph" :controls="false" :precision="2" :step="0.25" :min="-30" :max="30" placeholder="-4.00" />
                  </el-form-item>
                  <el-form-item label="CYL" prop="odCyl">
                    <el-input-number v-model="form.odCyl" :controls="false" :precision="2" :step="0.25" :min="-15" :max="15" placeholder="-0.75" />
                  </el-form-item>
                  <el-form-item label="AXIS" prop="odAxis">
                    <el-input-number v-model="form.odAxis" :controls="false" :precision="0" :step="1" :min="0" :max="180" placeholder="180" />
                  </el-form-item>
                  <el-form-item label="ADD" prop="odAdd">
                    <el-input-number v-model="form.odAdd" :controls="false" :precision="2" :step="0.25" :min="0" :max="5" placeholder="老视填" />
                  </el-form-item>
                  <el-form-item label="VA" prop="odVa">
                    <el-input v-model="form.odVa" placeholder="1.0" maxlength="10" />
                  </el-form-item>
                </div>
              </div>

              <div class="eye-card">
                <h3>左眼 OS</h3>
                <div class="eye-fields">
                  <el-form-item label="SPH" prop="osSph">
                    <el-input-number v-model="form.osSph" :controls="false" :precision="2" :step="0.25" :min="-30" :max="30" placeholder="-4.00" />
                  </el-form-item>
                  <el-form-item label="CYL" prop="osCyl">
                    <el-input-number v-model="form.osCyl" :controls="false" :precision="2" :step="0.25" :min="-15" :max="15" placeholder="-0.75" />
                  </el-form-item>
                  <el-form-item label="AXIS" prop="osAxis">
                    <el-input-number v-model="form.osAxis" :controls="false" :precision="0" :step="1" :min="0" :max="180" placeholder="180" />
                  </el-form-item>
                  <el-form-item label="ADD" prop="osAdd">
                    <el-input-number v-model="form.osAdd" :controls="false" :precision="2" :step="0.25" :min="0" :max="5" placeholder="老视填" />
                  </el-form-item>
                  <el-form-item label="VA" prop="osVa">
                    <el-input v-model="form.osVa" placeholder="1.0" maxlength="10" />
                  </el-form-item>
                </div>
              </div>
            </div>

            <h3 class="section-title">瞳距 / 眼压</h3>
            <div class="field-grid">
              <el-form-item label="验光日期" prop="examDate">
                <el-date-picker v-model="form.examDate" type="date" value-format="YYYY-MM-DD" :clearable="false" placeholder="选择验光日期" style="width: 100%" />
              </el-form-item>
              <el-form-item label="验光方式" prop="examType">
                <el-select v-model="form.examType" placeholder="选择验光方式" style="width: 100%">
                  <el-option v-for="item in EXAM_TYPES" :key="item.value" :label="item.label" :value="item.value" />
                </el-select>
              </el-form-item>
              <el-form-item label="PD 双眼瞳距" prop="pd">
                <el-input-number v-model="form.pd" :controls="false" :precision="1" :step="0.5" :min="40" :max="90" placeholder="64.0" />
              </el-form-item>
              <el-form-item label="PD_OD 右眼" prop="pdOd">
                <el-input-number v-model="form.pdOd" :controls="false" :precision="1" :step="0.5" :min="20" :max="50" placeholder="32.0" />
              </el-form-item>
              <el-form-item label="PD_OS 左眼" prop="pdOs">
                <el-input-number v-model="form.pdOs" :controls="false" :precision="1" :step="0.5" :min="20" :max="50" placeholder="32.0" />
              </el-form-item>
              <el-form-item label="PH_OD 右眼瞳高" prop="phOd">
                <el-input-number v-model="form.phOd" :controls="false" :precision="1" :step="0.5" :min="0" :max="60" placeholder="mm" />
              </el-form-item>
              <el-form-item label="PH_OS 左眼瞳高" prop="phOs">
                <el-input-number v-model="form.phOs" :controls="false" :precision="1" :step="0.5" :min="0" :max="60" placeholder="mm" />
              </el-form-item>
              <el-form-item label="IOP_OD 右眼眼压" prop="iopOd">
                <el-input-number v-model="form.iopOd" :controls="false" :precision="1" :step="0.5" :min="0" :max="60" placeholder="mmHg" />
              </el-form-item>
              <el-form-item label="IOP_OS 左眼眼压" prop="iopOs">
                <el-input-number v-model="form.iopOs" :controls="false" :precision="1" :step="0.5" :min="0" :max="60" placeholder="mmHg" />
              </el-form-item>
            </div>

            <el-form-item label="备注" prop="remark">
              <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit placeholder="配镜需求、用眼习惯等" />
            </el-form-item>
          </el-form>

          <el-form-item v-if="correction" :label="'更正原因 · 原单 ' + correction.recordNo" required>
            <el-input v-model="reason" maxlength="200" show-word-limit />
          </el-form-item>
          <div class="form-actions">
            <el-button v-if="!correction" :disabled="submitting" :loading="saving" @click="saveDraft">保存草稿</el-button>
            <el-button type="primary" :loading="submitting" :disabled="saving" @click="submitForm">{{ correction ? "提交更正版本" : "提交验光单" }}</el-button>
            <el-button link :disabled="saving || submitting" @click="resetForm">清空</el-button>
          </div>
        </div>
      </section>

      <!-- 质控结果 -->
      <OptometryQcPanel v-if="qcResult" :result="qcResult" />

      <!-- 我的草稿 -->
      <OptometryDrafts
        :drafts="drafts"
        :loading="draftsLoading"
        :failed="draftsFailed"
        :busy-id="draftBusyId"
        @retry="loadDrafts"
        @resume="resumeDraft"
        @submit="submitDraftRow"
        @discard="discardDraftRow"
      />
    </div>

    <!-- 只读处方详情 -->
    <PrescriptionDetailDrawer
      v-model="detailVisible"
      :record="detailRecord"
      :loading="detailLoading"
      :failed="detailFailed"
      :can-correct="detailRecord ? detailRecord.formStatus !== 'DRAFT' && hasAnyRole(['OPTOMETRY', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']) : false"
      @retry="openRecord({ id: detailNo })"
      @correct="startCorrection(detailRecord)"
    />
  </ConsoleShell>
</template>

<style scoped>
.trend-section { border-top: 1px solid var(--ml-line); }
.trend-header { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; }
.trend-header h3 { margin: 0; font-size: var(--ml-fs-base); font-weight: 500; }
.member-row {
  display: flex;
  align-items: center;
  gap: var(--ml-gap-4);
  flex-wrap: wrap;
}

.option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-4);
}

.option-meta {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.member-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px var(--ml-gap-3);
  border: 1px solid var(--ml-brand-line);
  border-radius: var(--ml-radius);
  background: var(--ml-brand-soft);
}

.member-name {
  font-size: var(--ml-fs-base);
  font-weight: 500;
  color: var(--ml-brand);
}

.member-meta {
  display: flex;
  gap: var(--ml-gap-3);
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-2);
}

.eye-fields :deep(.el-input-number),
.field-grid :deep(.el-input-number) {
  width: 100%;
}

.form-actions {
  display: flex;
  align-items: center;
  gap: var(--ml-gap-2);
  margin-top: var(--ml-gap-3);
}

.detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--ml-gap-3);
  padding-bottom: var(--ml-gap-3);
  border-bottom: 1px solid var(--ml-line);
}

.detail-head h3 {
  margin: 0;
  font-size: var(--ml-fs-lg);
  font-weight: 500;
}

.detail-head p {
  margin: 4px 0 0;
}
</style>
