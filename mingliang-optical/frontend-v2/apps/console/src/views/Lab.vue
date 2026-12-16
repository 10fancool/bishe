<script setup>
/**
 * 加工中心：六道工序（选片→磨边→装配→质检→包装→到店）。
 * 推进接口一次只走一道，服务端在第一道把订单转「加工中」、
 * 最后一道转「待取镜」，前端不自己改订单状态。
 */
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ConsoleShell from '@/components/ConsoleShell.vue'
import { LAB_NODES, dateTimeText, labNodeName, lensTypeLabel } from '@ml/shared'
import { usePolling } from '@ml/ui'
import { api, hasAnyRole, session } from '@/session'
import { canSeeNav } from '@/nav'

const LAB_STATUS = { PROCESSING: '加工中', DONE: '已完成', CANCELLED: '已取消' }
const LAB_FILTERS = { WAITING: '待加工', WORKING: '工序进行中', QUALITY: '待质检', REWORK: '返工中',
  PACKING: '待包装', ...LAB_STATUS }

const PAGE_SIZE = 10
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(true)
const failed = ref('')
const route = useRoute()
const status = ref(Object.hasOwn(LAB_FILTERS, route.query.status) ? route.query.status : 'PROCESSING')
const orderNumber = computed(() => {
  const number = route.query.orderNo
  return typeof number === 'string' && /^[\w-]{1,64}$/.test(number) ? number : ''
})
const canOpenOrder = computed(() => canSeeNav('/orders', session.user?.menus))
const parent = ref(null)
const paused = computed(() => !parent.value || parent.value.pendingAction || !['PENDING_LAB', 'LAB', 'PENDING_QC'].includes(parent.value.status))

const drawerVisible = ref(false)
const lab = ref(null)
const nodes = ref([])
const detailLoading = ref(false)
const detailFailed = ref('')
const detailNo = ref('')
const advanceLoading = ref(false)

const nodeMap = computed(() => {
  const map = {}
  for (const node of nodes.value) map[node.nodeCode] = node
  return map
})

const activeSeq = computed(() => lab.value?.currentSeq ?? 0)
const canAdvance = computed(() => hasAnyRole(['LAB', 'QC', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']))
const nextNode = computed(() => {
  if (!lab.value || lab.value.status !== 'PROCESSING' || paused.value) return null
  return LAB_NODES[lab.value.currentSeq] || null
})

/**
 * 工序职责分离（与后端 LabService.advance 一致）：
 * 质检节点只有质检岗/店长/总部/管理员能完成；
 * 包装、到店由加工技师或质检岗推进；选片、磨边、装配由加工岗完成。
 */
const canAdvanceNext = computed(() => {
  if (!nextNode.value) return false
  const code = nextNode.value.code
  if (code === 'QC') {
    return hasAnyRole(['QC', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN'])
  }
  if (code === 'PACK' || code === 'ARRIVE') {
    return hasAnyRole(['LAB', 'QC', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN'])
  }
  return hasAnyRole(['LAB', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN'])
})
const advanceHint = computed(() => {
  if (!canAdvance.value) return '当前岗位只能查看进度，不能推进工序'
  if (lab.value?.status === 'CANCELLED') return '加工已取消，仅保留历史记录'
  if (lab.value?.status === 'PROCESSING' && paused.value) return '订单售后处理中或状态已变化，暂停加工与质检'
  if (!nextNode.value) return ''
  if (lab.value?.status === 'DONE') return '六道工序已全部完成，订单已转「待取镜」'
  // 任何一道工序无权推进都要说明原因，不能只把按钮置灰
  if (!canAdvanceNext.value) {
    if (nextNode.value.code === 'QC') return '质检工序由质检岗/店长完成'
    if (nextNode.value.code === 'PACK' || nextNode.value.code === 'ARRIVE') {
      return `${nextNode.value.label}工序由加工岗/质检岗/店长完成`
    }
    return `${nextNode.value.label}工序由加工岗/店长完成`
  }
  return ''
})

function currentStepText(row) {
  if (row.status === 'CANCELLED') return '已退出加工队列'
  if (row.status === 'DONE') return '全部工序完成'
  if (!row.currentSeq) return '待开始（选片）'
  return `已完成 ${labNodeName(LAB_NODES[row.currentSeq - 1]?.code)}`
}

function statusLabel(code) {
  return LAB_STATUS[code] || code || '—'
}

let listSequence = 0
async function load() {
  const sequence = ++listSequence
  loading.value = true
  failed.value = ''
  try {
    const params = { page: page.value, size: PAGE_SIZE }
    if (status.value) params.status = status.value
    const data = await (orderNumber.value ? api.lab.byOrder(orderNumber.value) : api.lab.list(params))
    if (sequence !== listSequence) return
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total ?? rows.value.length)
  } catch (e) {
    if (sequence === listSequence) failed.value = e.message
  } finally {
    if (sequence === listSequence) loading.value = false
  }
}

/** 状态筛选变化回到第一页再加载 */
function onFilterChange() {
  page.value = 1
  load()
}

async function open(labNo) {
  drawerVisible.value = true
  detailNo.value = labNo
  await loadDetail(labNo)
}

let seq = 0
async function loadDetail(labNo) {
  const id = ++seq
  parent.value = null
  detailLoading.value = true
  detailFailed.value = ''
  lab.value = null
  nodes.value = []
  try {
    const data = await api.lab.detail(labNo)
    const order = data?.lab?.status === 'PROCESSING' ? (await api.order.detail(data.lab.orderNo))?.order : null
    if (id !== seq) return
    parent.value = order
    lab.value = data?.lab || null
    nodes.value = data?.nodes || []
  } catch (e) {
    if (id === seq) detailFailed.value = e.message
  } finally {
    if (id === seq) detailLoading.value = false
  }
}

watch(() => [orderNumber.value, route.query.labNo, route.query.status], async ([orderNo, labNo, nextStatus], previous, onCleanup) => {
  let active = true
  onCleanup(() => { active = false })
  status.value = Object.hasOwn(LAB_FILTERS, nextStatus) ? nextStatus : 'PROCESSING'
  page.value = 1
  drawerVisible.value = false
  const list = load()
  if (typeof labNo === 'string' && /^[\w-]{1,64}$/.test(labNo)) {
    await open(labNo)
  } else if (orderNo) {
    await list
    if (active && !failed.value && rows.value.length === 1) await open(rows.value[0].labNo)
  }
}, { immediate: true })

/** 推进下一道：成功后刷新详情和列表，列表里的当前工序立即更新 */
async function advance() {
  if (advanceLoading.value || !canAdvanceNext.value) return
  advanceLoading.value = true
  try {
    const node = await api.lab.advance(lab.value.labNo)
    ElMessage.success(`已完成「${node?.nodeName || '下一道'}」工序`)
    await Promise.all([loadDetail(lab.value.labNo), load()])
    if (lab.value?.status === 'DONE') {
      ElMessage.success('六道工序全部完成，订单已转「待取镜」')
    }
  } catch (e) {
    ElMessage.error(e.message)
    await Promise.all([loadDetail(detailNo.value), load()])
  } finally {
    advanceLoading.value = false
  }
}

/** 质检不合格：记录原因并退回返工 */
async function failQc() {
  if (advanceLoading.value || !canAdvanceNext.value) return
  advanceLoading.value = true
  let reason = ''
  try {
    const result = await ElMessageBox.prompt(
      '请填写质检不合格原因，提交后加工单退回选片工序返工。',
      '质检不合格',
      {
        confirmButtonText: '确认退回',
        cancelButtonText: '取消',
        inputType: 'textarea',
        inputValidator: (value) => (value && value.trim() ? true : '请填写不合格原因')
      }
    )
    reason = result.value.trim()
  } catch {
    advanceLoading.value = false
    return
  }
  try {
    await api.lab.fail(lab.value.labNo, reason)
    ElMessage.success('已记录质检不合格，加工单退回返工')
    await Promise.all([loadDetail(lab.value.labNo), load()])
  } catch (e) {
    ElMessage.error(e.message)
    await Promise.all([loadDetail(detailNo.value), load()])
  } finally {
    advanceLoading.value = false
  }
}
usePolling(() => drawerVisible.value && !advanceLoading.value && !detailLoading.value && lab.value?.status === 'PROCESSING', async () => {
  const current = lab.value
  try {
    const result = await api.order.detail(current.orderNo)
    if (lab.value !== current || advanceLoading.value) return
    parent.value = result.order
    if (['CANCELLED', 'REFUNDED'].includes(result.order.status)) await Promise.all([loadDetail(current.labNo), load()])
  } catch (e) {
    if (lab.value === current) { parent.value = null; detailFailed.value = e.message; lab.value = null }
  }
})
</script>

<template>
  <ConsoleShell title="加工中心">
    <template #actions>
      <div v-if="orderNumber" class="ml-row wrap">
        <span class="ml-num">订单 {{ orderNumber }}</span>
        <RouterLink to="/lab" class="handoff-link">查看全部加工单</RouterLink>
      </div>
      <el-select v-else v-model="status" placeholder="全部状态" clearable style="width: 150px" @change="onFilterChange">
        <el-option v-for="(label, code) in LAB_FILTERS" :key="code" :label="label" :value="code" />
      </el-select>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </template>

    <section class="panel">
      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>
      <StateBlock v-else-if="rows.length === 0" title="没有加工单" desc="订单支付后自动生成加工单" />

        <template v-else>
          <el-table :data="rows" size="small">
        <el-table-column prop="labNo" label="加工单号" min-width="150" />
        <el-table-column prop="orderNo" label="订单号" min-width="150" />
        <el-table-column label="门店" width="70">
          <template #default="{ row }"><span class="ml-num">{{ row.storeId }}</span></template>
        </el-table-column>
        <el-table-column label="镜片类型" width="120">
          <template #default="{ row }">{{ lensTypeLabel(row.lensType) }}</template>
        </el-table-column>
        <el-table-column label="当前工序" min-width="150">
          <template #default="{ row }">{{ currentStepText(row) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'DONE' ? 'success' : 'info'">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="预计完成" width="150">
          <template #default="{ row }"><span class="ml-num">{{ dateTimeText(row.expectTime) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right">
          <template #default="{ row }">
            <el-button link size="small" @click="open(row.labNo)">详情</el-button>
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

    <el-drawer v-model="drawerVisible" title="加工详情" size="min(560px, 100vw)">
      <StateBlock v-if="detailLoading" state="loading" />
      <StateBlock v-else-if="detailFailed" state="error" :desc="detailFailed">
        <el-button size="small" @click="loadDetail(detailNo)">重试</el-button>
      </StateBlock>

      <template v-else-if="lab">
        <div class="detail-head">
          <div>
            <h3 class="ml-num">{{ lab.labNo }}</h3>
            <p class="muted">
              <RouterLink v-if="canOpenOrder" :to="{ path: '/orders', query: { orderNo: lab.orderNo } }" class="handoff-link">
                {{ lab.status === 'DONE' ? '打开取镜订单' : '打开订单' }} {{ lab.orderNo }} →
              </RouterLink>
              <span v-else>订单 {{ lab.orderNo }}</span>
            </p>
          </div>
          <el-tag :type="lab.status === 'DONE' ? 'success' : 'info'">{{ statusLabel(lab.status) }}</el-tag>
        </div>

        <div class="detail-grid" style="margin-top: 12px">
          <div class="kv"><span>镜片类型</span><strong>{{ lensTypeLabel(lab.lensType) }}</strong></div>
          <div class="kv"><span>商品</span><strong>{{ lab.skuName || '—' }}</strong></div>
          <div class="kv"><span>建单时间</span><strong class="ml-num">{{ dateTimeText(lab.createTime) }}</strong></div>
          <div class="kv"><span>预计完成</span><strong class="ml-num">{{ dateTimeText(lab.expectTime) }}</strong></div>
        </div>

        <h4 class="section-title">工序进度</h4>
        <p v-if="advanceHint" class="muted">{{ advanceHint }}</p>
        <el-steps direction="vertical" :active="activeSeq" finish-status="success">
          <el-step v-for="nodeDef in LAB_NODES" :key="nodeDef.code" :title="nodeDef.label">
            <template #description>
              <div class="step-desc">
                <el-tag
                  size="small"
                  :type="nodeMap[nodeDef.code]?.status === 'DONE'
                    ? 'success'
                    : nodeMap[nodeDef.code]?.status === 'FAILED' ? 'danger' : 'info'"
                >
                  {{ nodeMap[nodeDef.code]?.status === 'DONE'
                    ? '已完成'
                    : nodeMap[nodeDef.code]?.status === 'FAILED' ? '不合格' : '待处理' }}
                </el-tag>
                <span v-if="nodeMap[nodeDef.code]?.operator">操作人：{{ nodeMap[nodeDef.code].operator }}</span>
                <span v-if="nodeMap[nodeDef.code]?.finishTime">
                  完成于 <span class="ml-num">{{ dateTimeText(nodeMap[nodeDef.code].finishTime) }}</span>
                </span>
              </div>
            </template>
          </el-step>
        </el-steps>

        <div class="drawer-actions">
          <el-tooltip :disabled="!advanceHint" :content="advanceHint" placement="top">
            <span class="action-wrap">
              <el-button
                v-if="canAdvance && lab.status === 'PROCESSING'"
                type="primary"
                :disabled="lab.status === 'DONE' || !canAdvanceNext"
                :loading="advanceLoading"
                @click="advance"
              >
                {{ lab.status === 'DONE' ? '已全部完成' : '推进下一道' }}
              </el-button>
            </span>
          </el-tooltip>
          <el-button
            v-if="nextNode?.code === 'QC' && canAdvanceNext && lab.status !== 'DONE'"
            type="danger"
            plain
            :loading="advanceLoading"
            @click="failQc"
          >
            质检不合格 / 退回返工
          </el-button>
          <span v-if="!canAdvance" class="muted">当前岗位只能查看进度，不能推进工序</span>
        </div>
      </template>
    </el-drawer>
  </ConsoleShell>
</template>

<style scoped>
.handoff-link { color: var(--ml-brand); font-size: var(--ml-fs-sm); text-decoration: none; }
.handoff-link:hover { text-decoration: underline; }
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

.step-desc {
  display: flex;
  align-items: center;
  gap: var(--ml-gap-2);
  flex-wrap: wrap;
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.drawer-actions {
  margin-top: var(--ml-gap-4);
  padding-top: var(--ml-gap-4);
  border-top: 1px solid var(--ml-line);
}

.action-wrap {
  display: inline-flex;
  align-items: center;
}
</style>
