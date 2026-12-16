<script setup>
/**
 * 处方复核：只处理 riskLevel=HIGH 且 reviewStatus=PENDING 的验光单。
 * 规则在服务端：复核人不能与原验光师同账号，驳回必须填原因。
 */
import { nextTick, computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ConsoleShell from '@/components/ConsoleShell.vue'
import {
  axisText,
  dateText,
  dateTimeText,
  diopter,
  equivalentSphere,
  examTypeLabel,
  reviewStatus,
  riskLevel
} from '@ml/shared'
import { api, session } from '@/session'
import { elTagType } from '@/utils'

const list = ref([])
const loading = ref(true)
const failed = ref('')
const page = ref(1)
const PAGE_SIZE = 20
const total = ref(0)
const route = useRoute()

const drawerVisible = ref(false)
const detail = ref(null)
const detailLoading = ref(false)
const detailFailed = ref('')
const detailNo = ref(null)

const passLoading = ref(false)
const rejectVisible = ref(false)
const rejectLoading = ref(false)
const rejectFormRef = ref(null)
const rejectForm = ref({ remark: '' })
const rejectRules = {
  remark: [{ required: true, message: '驳回必须填写原因', trigger: ['blur', 'change'] }]
}

/**
 * 复核权限口径（与后端 OptometryService.review 一致）：
 * - STORE_MGR 可复核本店处方；
 * - 其他员工凭单据级授权 RX_REVIEW 可复核指定验光单；
 * - HQ_OPS / SYS_ADMIN 可见队列督办，但不能执行临床复核动作。
 */
const GRANT_PERMISSION = 'RX_REVIEW'
const GRANT_RESOURCE = 'OPTOMETRY' // 与后端 RoleCode.RESOURCE_OPTOMETRY 一致（38 号迁移已统一拼写）

function canReviewRow(row) {
  if (!row || row.superseded || row.reviewStatus !== 'PENDING') return false
  if (row.ownerUserId === session.user?.userId) return false
  const roles = session.user?.roles || []
  if (roles.includes('STORE_MGR') && row.storeId === session.user?.storeId) return true
  const grants = session.user?.resourceGrants || []
  return grants.includes(`${GRANT_PERMISSION}|${GRANT_RESOURCE}|${row?.id}|${row?.storeId}`)
}

const supervisorOnly = computed(() => {
  const roles = session.user?.roles || []
  return !roles.includes('STORE_MGR')
    && (roles.includes('HQ_OPS') || roles.includes('SYS_ADMIN'))
})

const canReviewDetail = computed(() => canReviewRow(detail.value))

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const data = await api.optometry.pending(page.value, PAGE_SIZE)
    list.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total || list.value.length)
  } catch (e) {
    failed.value = e.message
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

onMounted(load)

function open(id) {
  drawerVisible.value = true
  detailNo.value = id
  loadDetail(id)
}

let detailSequence = 0
async function loadDetail(id) {
  const sequence = ++detailSequence
  detailLoading.value = true
  detailFailed.value = ''
  detail.value = null
  try {
    const record = await api.optometry.detail(id)
    if (sequence === detailSequence) detail.value = record
  } catch (e) {
    if (sequence === detailSequence) detailFailed.value = e.message
  } finally {
    if (sequence === detailSequence) detailLoading.value = false
  }
}

watch(() => route.query.recordId, id => {
  if (typeof id === 'string' && /^[1-9]\d*$/.test(id)) open(id)
}, { immediate: true })

async function pass() {
  if (!canReviewDetail.value || passLoading.value || rejectLoading.value) return
  const id = detail.value.id
  passLoading.value = true
  try {
    await ElMessageBox.confirm(
      `确认复核通过处方 ${detail.value?.recordNo || ''}？通过后该处方可用于下单。`,
      '复核通过',
      { type: 'warning', confirmButtonText: '通过', cancelButtonText: '取消' }
    )
  } catch {
    passLoading.value = false
    return
  }
  try {
    await api.optometry.review(id, true, '')
    ElMessage.success('复核通过，处方可用于下单')
    if (String(detailNo.value) === String(id)) drawerVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await Promise.all([load(), loadDetail(detailNo.value)])
  } finally {
    passLoading.value = false
  }
}

function openReject() {
  rejectForm.value = { remark: '' }
  rejectVisible.value = true
  nextTick(() => rejectFormRef.value?.clearValidate())
}

async function confirmReject() {
  if (!rejectFormRef.value) return
  try {
    await rejectFormRef.value.validate()
  } catch {
    return
  }
  if (!canReviewDetail.value || passLoading.value || rejectLoading.value) return
  rejectLoading.value = true
  try {
    await api.optometry.review(detailNo.value, false, rejectForm.value.remark.trim())
    ElMessage.success('已驳回，验光师需要重新验光')
    rejectVisible.value = false
    drawerVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await Promise.all([load(), loadDetail(detailNo.value)])
  } finally {
    rejectLoading.value = false
  }
}
</script>

<template>
  <ConsoleShell title="处方复核" subtitle="高风险处方">
    <template #actions>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </template>

    <section class="panel">
      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>
      <StateBlock
        v-else-if="list.length === 0"
        title="当前没有待复核的高风险处方"
        desc="命中质控规则的高风险处方会自动进入这里"
      />

      <el-table v-else :data="list" size="small">
        <el-table-column prop="recordNo" label="处方号" min-width="140" />
        <el-table-column prop="memberId" label="会员" width="80" />
        <el-table-column label="验光师" width="110">
          <template #default="{ row }">{{ row.ownerName || row.optometristId || '—' }}</template>
        </el-table-column>
        <el-table-column label="验光日期" width="110">
          <template #default="{ row }"><span class="ml-num">{{ dateText(row.examDate) }}</span></template>
        </el-table-column>
        <el-table-column label="风险原因" min-width="230">
          <template #default="{ row }">{{ row.riskReason || '—' }}</template>
        </el-table-column>
        <el-table-column label="验配提示" min-width="200">
          <template #default="{ row }">{{ row.fittingFlag || '无' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              size="small"
              :type="canReviewRow(row) ? 'primary' : 'default'"
              @click="open(row.id)"
            >
              {{ canReviewRow(row) ? '复核' : '查看' }}
            </el-button>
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

    <el-drawer v-model="drawerVisible" title="处方复核" size="min(580px, 100vw)">
      <StateBlock v-if="detailLoading" state="loading" />
      <StateBlock v-else-if="detailFailed" state="error" :desc="detailFailed">
        <el-button size="small" @click="loadDetail(detailNo)">重试</el-button>
      </StateBlock>

      <template v-else-if="detail">
        <div class="detail-head">
          <div>
            <h3 class="ml-num">{{ detail.recordNo }}</h3>
            <p class="muted"><span class="ml-num">{{ dateText(detail.examDate) }}</span> · {{ examTypeLabel(detail.examType) }}</p>
          </div>
          <el-tag :type="elTagType(riskLevel(detail.riskLevel).tone)">
            {{ riskLevel(detail.riskLevel).label }}
          </el-tag>
        </div>

        <el-alert
          v-if="detail.riskLevel === 'HIGH'"
          type="warning"
          :closable="false"
          show-icon
          title="高风险原因"
          :description="detail.riskReason || '命中高风险质控规则'"
          style="margin-top: 12px"
        />
        <el-alert
          v-if="detail.fittingFlag"
          type="info"
          :closable="false"
          show-icon
          title="验配提示"
          :description="detail.fittingFlag"
          style="margin-top: 8px"
        />

        <h4 class="section-title">右眼 OD</h4>
        <div class="detail-grid">
          <div class="kv"><span>SPH 球镜</span><strong class="ml-num">{{ diopter(detail.odSph) }}</strong></div>
          <div class="kv"><span>CYL 柱镜</span><strong class="ml-num">{{ diopter(detail.odCyl) }}</strong></div>
          <div class="kv"><span>AXIS 轴位</span><strong class="ml-num">{{ axisText(detail.odAxis) }}</strong></div>
          <div class="kv"><span>ADD 下加光</span><strong class="ml-num">{{ diopter(detail.odAdd) }}</strong></div>
          <div class="kv"><span>VA 视力</span><strong>{{ detail.odVa || '—' }}</strong></div>
          <div class="kv"><span>等效球镜</span><strong class="ml-num">{{ diopter(equivalentSphere(detail.odSph, detail.odCyl)) }}</strong></div>
        </div>

        <h4 class="section-title">左眼 OS</h4>
        <div class="detail-grid">
          <div class="kv"><span>SPH 球镜</span><strong class="ml-num">{{ diopter(detail.osSph) }}</strong></div>
          <div class="kv"><span>CYL 柱镜</span><strong class="ml-num">{{ diopter(detail.osCyl) }}</strong></div>
          <div class="kv"><span>AXIS 轴位</span><strong class="ml-num">{{ axisText(detail.osAxis) }}</strong></div>
          <div class="kv"><span>ADD 下加光</span><strong class="ml-num">{{ diopter(detail.osAdd) }}</strong></div>
          <div class="kv"><span>VA 视力</span><strong>{{ detail.osVa || '—' }}</strong></div>
          <div class="kv"><span>等效球镜</span><strong class="ml-num">{{ diopter(equivalentSphere(detail.osSph, detail.osCyl)) }}</strong></div>
        </div>

        <h4 class="section-title">瞳距 / 眼压</h4>
        <div class="detail-grid">
          <div class="kv"><span>PD 双眼</span><strong class="ml-num">{{ detail.pd ?? '—' }}</strong></div>
          <div class="kv"><span>PD_OD / PD_OS</span><strong class="ml-num">{{ detail.pdOd ?? '—' }} / {{ detail.pdOs ?? '—' }}</strong></div>
          <div class="kv"><span>PH_OD / PH_OS</span><strong class="ml-num">{{ detail.phOd ?? '—' }} / {{ detail.phOs ?? '—' }}</strong></div>
          <div class="kv"><span>IOP_OD / IOP_OS</span><strong class="ml-num">{{ detail.iopOd ?? '—' }} / {{ detail.iopOs ?? '—' }}</strong></div>
        </div>

        <h4 class="section-title">质控与复核</h4>
        <div class="detail-grid">
          <div class="kv"><span>复核状态</span><strong>{{ reviewStatus(detail.reviewStatus) }}</strong></div>
          <div class="kv"><span>处方有效期</span><strong class="ml-num">{{ dateText(detail.validUntil) }}</strong></div>
          <div class="kv"><span>原验光师</span><strong>{{ detail.ownerName || '—' }}</strong></div>
          <div class="kv"><span>提交时间</span><strong class="ml-num">{{ dateTimeText(detail.updateTime) }}</strong></div>
        </div>

        <p v-if="detail.remark" class="tip">备注：{{ detail.remark }}</p>

        <el-alert
          v-if="supervisorOnly && !canReviewDetail"
          type="info"
          :closable="false"
          show-icon
          title="仅督办"
          description="仅可督办进度；复核由店长或获单据授权的员工执行。"
          style="margin-bottom: 12px"
        />

        <div v-if="canReviewDetail" class="drawer-actions">
          <el-button type="primary" :loading="passLoading" @click="pass">通过复核</el-button>
          <el-button type="danger" plain @click="openReject">驳回</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 驳回原因 -->
    <el-dialog v-model="rejectVisible" title="驳回处方" width="440" align-center>
      <p class="dlg-hint">
        驳回后需重新验光，请说明具体问题。
      </p>
      <el-form ref="rejectFormRef" :model="rejectForm" :rules="rejectRules" label-position="top">
        <el-form-item label="驳回原因" prop="remark">
          <el-input v-model="rejectForm.remark" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="例如：轴位与球镜不符，请重新验光" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="rejectLoading" @click="confirmReject">确认驳回</el-button>
      </template>
    </el-dialog>
  </ConsoleShell>
</template>

<style scoped>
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

.drawer-actions {
  display: flex;
  gap: var(--ml-gap-2);
  margin-top: var(--ml-gap-4);
  padding-top: var(--ml-gap-4);
  border-top: 1px solid var(--ml-line);
}
</style>
