<script setup>
import RefundQueue from '@/components/RefundQueue.vue'
/**
 * 订单作业台：列表 + 详情抽屉 + 取镜核销 / 未支付取消。
 * 履约状态由支付、加工质检和取镜核销自动推进，门店不再手动改状态，
 * 避免与 LabService 的六道工序形成双轨。
 */
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ConsoleShell from '@/components/ConsoleShell.vue'
import {
  ORDER_STATUS,
  auditActionLabel,
  dateTimeText,
  dateText,
  lensTypeLabel,
  money,
  orderStatus,
  orderStatusTone,
  pickupTypeLabel,
  refundStatus,
  refundType
} from '@ml/shared'
import { useClock, usePolling } from '@ml/ui'
import { orderHint, rxBlockReason } from '@ml/shared'
import { api, hasAnyRole, session } from '@/session'
import { canSeeNav } from '@/nav'
import { downloadBlob } from '@ml/api'
import { elTagType } from '@/utils'

/** 取镜核销与状态推进只对店员/店长开放，加工与质检岗位只读 */
const canOperate = computed(() => hasAnyRole(['SALES', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']))

/** 订单审核是独立岗位：与下单的店员分离，避免自审 */
const canAudit = computed(() => hasAnyRole(['ORDER_AUDIT', 'SYS_ADMIN']))

/** 退款/退货审核：店长、总部、管理员；申请人不能审核自己的申请由后端兜底 */
const canReviewRefund = computed(() => hasAnyRole(['STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']))

/** 跨店处方调阅：与后端 OptometryService.redeemShareGrant 的 8 岗位口径一致 */
const canRedeem = computed(() =>
  hasAnyRole(['SALES', 'OPTOMETRY', 'LAB', 'QC', 'STORE_MGR', 'ORDER_AUDIT', 'HQ_OPS', 'SYS_ADMIN'])
)

function mayAudit(order) {
  return canAudit.value && order?.status === 'PENDING_AUDIT' && !order.pendingAction &&
    (!order.operatorUserId || order.operatorUserId !== session.user?.userId)
}

function mayPickup(order) {
  return canOperate.value && order?.status === 'PENDING_PICKUP' && !order.pendingAction
}

function mayOpenLab(order) {
  return canSeeNav('/lab', session.user?.menus) && ['PENDING_LAB', 'LAB', 'PENDING_QC'].includes(order?.status)
}

const now = useClock()
const PAGE_SIZE = 10
const orders = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(true)
const failed = ref('')
const route = useRoute()
const status = ref(typeof route.query.status === 'string' ? route.query.status : '')
const keyword = ref('')
const exportLoading = ref(false)

const refundVisible = ref(false)
const refundQueue = ref(null)
const openRefunds = () => refundQueue.value?.open()

const pickupVisible = ref(false)
const pickupTarget = ref(null)
const pickupLoading = ref(false)
const pickupFormRef = ref(null)
const pickupForm = ref({ code: '' })
const pickupRules = {
  code: [
    {
      required: true,
      whitespace: true,
      message: '请输入顾客出示的 6 位取镜码',
      trigger: ['blur', 'change']
    }
  ]
}

const detailVisible = ref(false)
const detailNo = ref('')
const detail = ref(null)
const detailLoading = ref(false)
const detailFailed = ref('')
const cancelLoading = ref(false)

/** 未支付订单可以取消；支付后库存已实扣，需走退款流程，本项目不开放 */
const canCancel = computed(() =>
  canOperate.value && !detail.value?.order?.pendingAction && ['PENDING_AUDIT', 'PENDING_PAY'].includes(detail.value?.order?.status)
)
const nextStepHint = computed(() => {
  const order = detail.value?.order
  return orderHint(order, now.value) || {
    PENDING_AUDIT: '审核通过后，顾客可以在订单详情支付。',
    PENDING_PICKUP: '请顾客出示订单详情中的取镜码。'
  }[order?.status]
})

let loadSeq = 0
async function load(silent = false) {
  const seq = ++loadSeq
  if (silent !== true) loading.value = true
  failed.value = ''
  try {
    const params = { page: page.value, size: PAGE_SIZE }
    if (status.value) params.status = status.value
    if (keyword.value.trim()) params.keyword = keyword.value.trim()
    const data = await api.order.page(params)
    if (seq !== loadSeq) return
    orders.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total ?? orders.value.length)
  } catch (e) {
    if (seq === loadSeq) failed.value = e.message
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

onMounted(() => {
  load()
  if (route.query.panel === 'refunds' && canReviewRefund.value) openRefunds()
})

/** 状态筛选变化回到第一页再加载 */
function onFilterChange() {
  page.value = 1
  load()
}

function resetFilters() {
  status.value = ''
  keyword.value = ''
  page.value = 1
  load()
}

async function exportOrders() {
  if (exportLoading.value) return
  exportLoading.value = true
  try {
    const blob = await api.order.exportCsv({ status: status.value || undefined, keyword: keyword.value.trim() || undefined })
    const stamp = new Date().toISOString().slice(0, 19).replace(/[-:T]/g, '')
    downloadBlob(blob, `orders-${stamp}.csv`)
  } catch (e) {
    ElMessage.error(e.message || '导出失败')
  } finally {
    exportLoading.value = false
  }
}

function openPickup(order) {
  if (!mayPickup(order)) return
  pickupTarget.value = order
  // 取镜码必须由顾客出示后现场输入，不能从订单数据里预填，否则核销等于没校验
  pickupForm.value = { code: '' }
  pickupVisible.value = true
  nextTick(() => pickupFormRef.value?.clearValidate())
}

/** 取镜核销：码错误由服务端拒绝，前端只负责把结果说清楚 */
async function confirmPickup() {
  if (!pickupFormRef.value) return
  try {
    await pickupFormRef.value.validate()
  } catch {
    return
  }
  if (pickupLoading.value || !canOperate.value || pickupTarget.value?.pendingAction) return
  const code = pickupForm.value.code.trim()
  pickupLoading.value = true
  try {
    await api.order.pickup(pickupTarget.value.orderNo, code)
    ElMessage.success(`订单 ${pickupTarget.value.orderNo} 已完成取镜`)
    pickupVisible.value = false
    await load()
    if (detailVisible.value && detail.value?.order?.orderNo === pickupTarget.value.orderNo) {
      await loadDetail(pickupTarget.value.orderNo)
    }
  } catch (e) {
    await reconcile(e)
  } finally {
    pickupLoading.value = false
  }
}

/* ---------------- 订单审核（独立审核岗） ---------------- */
const auditVisible = ref(false)
const auditTarget = ref(null)
const auditLoading = ref(false)
const auditFormRef = ref(null)
const auditForm = ref({ remark: '' })
const auditRules = {
  remark: [
    {
      required: true,
      whitespace: true,
      message: '请填写驳回原因，会写入审核记录并通知顾客',
      trigger: ['blur', 'change']
    }
  ]
}

async function passAudit(order) {
  if (!mayAudit(order) || auditLoading.value) return
  auditLoading.value = true
  try {
    await ElMessageBox.confirm(
      `确认订单 ${order.orderNo} 审核通过？通过后顾客可进入支付。`,
      '审核通过',
      { type: 'info', confirmButtonText: '确认通过', cancelButtonText: '取消' }
    )
  } catch {
    auditLoading.value = false
    return
  }
  try {
    await api.order.audit(order.orderNo, true, '')
    ElMessage.success(`订单 ${order.orderNo} 已审核通过`)
    await load()
    if (detailVisible.value && detail.value?.order?.orderNo === order.orderNo) {
      await loadDetail(order.orderNo)
    }
  } catch (e) {
    await reconcile(e)
  } finally {
    auditLoading.value = false
  }
}

function openReject(order) {
  if (!mayAudit(order) || auditLoading.value) return
  auditTarget.value = order
  auditForm.value = { remark: '' }
  auditVisible.value = true
  nextTick(() => auditFormRef.value?.clearValidate())
}

async function confirmReject() {
  if (!auditFormRef.value || auditLoading.value) return
  try {
    await auditFormRef.value.validate()
  } catch {
    return
  }
  if (auditLoading.value || !mayAudit(auditTarget.value)) return
  auditLoading.value = true
  try {
    await api.order.audit(auditTarget.value.orderNo, false, auditForm.value.remark.trim())
    ElMessage.success(`订单 ${auditTarget.value.orderNo} 已驳回，库存与优惠已退回`)
    auditVisible.value = false
    await load()
    if (detailVisible.value && detail.value?.order?.orderNo === auditTarget.value.orderNo) {
      await loadDetail(auditTarget.value.orderNo)
    }
  } catch (e) {
    await reconcile(e)
  } finally {
    auditLoading.value = false
  }
}

const shareVisible = ref(false)
const shareCode = ref('')
const shareLoading = ref(false)
const sharedRx = ref(null)

function openShare() {
  shareCode.value = ''
  sharedRx.value = null
  shareVisible.value = true
}
async function redeemShare() {
  if (shareLoading.value || !canRedeem.value) return
  if (!/^[A-HJ-NP-Z2-9]{10}$/i.test(shareCode.value.trim())) {
    ElMessage.warning('请输入顾客出示的 10 位调阅码')
    return
  }
  shareLoading.value = true
  try {
    // 总部账号（无本店归属）调阅时须指定目标门店；门店岗位后端会强制使用本店
    const storeId = detail.value?.order?.storeId ?? undefined
    sharedRx.value = await api.optometry.redeemShare(shareCode.value.trim().toUpperCase(), storeId)
    const order = detail.value?.order
    if (canOperate.value && order && !order.pendingAction && !order.prescriptionId && !rxBlockReason(sharedRx.value) && ['DRAFT', 'PENDING_AUDIT', 'PENDING_PAY'].includes(order.status)) {
      await api.order.bindPrescription(order.orderNo, sharedRx.value.id)
      ElMessage.success(`已调阅并绑定处方 ${sharedRx.value.recordNo}`)
      shareVisible.value = false
      await Promise.all([load(), loadDetail(order.orderNo)])
    } else {
      ElMessage.success(`已调阅处方 ${sharedRx.value.recordNo}，权限 30 分钟内有效`)
    }
  } catch (e) { await reconcile(e) } finally { shareLoading.value = false }
}

function openDetail(row) {
  detailVisible.value = true
  detailNo.value = row.orderNo
  loadDetail(row.orderNo)
}

let detailSeq = 0
async function loadDetail(orderNo, silent = false) {
  const seq = ++detailSeq
  if (!silent) { detailLoading.value = true; detail.value = null }
  detailFailed.value = ''
  try {
    const data = await api.order.detail(orderNo)
    if (seq === detailSeq) detail.value = data
  } catch (e) {
    if (seq === detailSeq) detailFailed.value = e.message
  } finally {
    if (seq === detailSeq) detailLoading.value = false
  }
}

watch(() => route.query.orderNo, number => {
  if (typeof number === 'string' && /^[\w-]{1,64}$/.test(number)) openDetail({ orderNo: number })
}, { immediate: true })

/** 取消未支付订单：释放库存、优惠券与抵扣积分 */
async function cancelOrder() {
  const order = detail.value?.order
  if (!order || cancelLoading.value) return
  if (!canCancel.value) {
    ElMessage.warning('只有未支付订单可以取消')
    return
  }
  cancelLoading.value = true
  try {
    await ElMessageBox.confirm(
      `确认取消订单 ${order.orderNo}？库存、优惠券与抵扣积分会一并退回。`,
      '取消订单',
      { type: 'warning', confirmButtonText: '确认取消', cancelButtonText: '再想想' }
    )
  } catch {
    cancelLoading.value = false
    return
  }
  try {
    await api.order.advance(order.orderNo, 'CANCELLED')
    ElMessage.success('订单已取消，库存与优惠已释放')
    await Promise.all([load(), loadDetail(order.orderNo)])
  } catch (e) {
    await reconcile(e)
  } finally {
    cancelLoading.value = false
  }
}
async function refreshOrders() {
  await Promise.all([load(true), detailVisible.value && loadDetail(detailNo.value, true), refundVisible.value && refundQueue.value?.refresh()])
}
async function reconcile(e) {
  if (e.accepted) ElMessage.info(e.message)
  else ElMessage.error(e.message)
  if (e.code === 409 || e.accepted || !e.code) await refreshOrders()
}
usePolling(() => !loading.value && !detailLoading.value && !failed.value &&
  (orders.value.some(o => o.pendingAction) || (detailVisible.value && detail.value?.order?.pendingAction)), refreshOrders)
</script>

<template>
  <ConsoleShell title="订单管理">
    <template #actions>
      <el-input v-model="keyword" clearable placeholder="订单号或会员编号" style="width: 180px"
        @keyup.enter="onFilterChange" @clear="onFilterChange" />
      <el-select v-model="status" placeholder="全部状态" clearable style="width: 150px" @change="onFilterChange">
        <el-option v-for="(label, code) in ORDER_STATUS" :key="code" :label="label" :value="code" />
        <el-option label="审核超时" value="AUDIT_OVERDUE" />
      </el-select>
      <el-button :loading="loading" @click="onFilterChange">查询</el-button>
      <el-button v-if="canOperate" :loading="exportLoading" @click="exportOrders">导出</el-button>
      <el-button v-if="canReviewRefund" @click="openRefunds">退款审核</el-button>
      <el-button v-if="status || keyword" link @click="resetFilters">清空筛选</el-button>
    </template>

    <p v-if="canAudit && !canOperate" class="tip">当前岗位可审核订单，取镜核销由店员或店长执行。</p>
    <p v-else-if="!canOperate" class="tip">
      当前岗位仅可查看订单；取镜核销由店员 / 店长操作，未支付订单可取消。
    </p>
    <p v-else-if="!canAudit" class="tip">
      「待审核」订单由审核岗处理；履约状态由支付、加工质检与取镜核销自动推进。
    </p>

    <section class="panel">
      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>
      <StateBlock v-else-if="orders.length === 0" title="没有符合条件的订单" desc="调整或清空状态筛选" />

      <template v-else>
        <el-table :data="orders" size="small">
        <el-table-column prop="orderNo" label="订单号" min-width="150" />
        <el-table-column label="会员" min-width="110"><template #default="{ row }">{{ row.memberName || '会员' }}</template></el-table-column>
        <el-table-column label="门店" min-width="130"><template #default="{ row }">{{ row.storeName || '本店' }}</template></el-table-column>
        <el-table-column label="状态" min-width="155">
          <template #default="{ row }">
            <el-tag size="small" :type="elTagType(orderStatusTone(row.status))">
              {{ orderStatus(row.status) }}
            </el-tag>
            <div class="muted">{{ orderHint(row, now) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="110" align="right">
          <template #default="{ row }"><span class="ml-num">{{ money(row.totalAmount) }}</span></template>
        </el-table-column>
        <el-table-column label="处方" min-width="160">
          <template #default="{ row }">
            {{ row.prescriptionNo || '未绑定' }}
          </template>
        </el-table-column>
        <el-table-column label="创建" width="110">
          <template #default="{ row }"><span class="ml-num">{{ dateText(row.createTime) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="146" fixed="right">
          <template #default="{ row }">
            <el-button link size="small" @click="openDetail(row)">详情</el-button>
            <template v-if="mayAudit(row)">
              <el-button link size="small" type="primary" :loading="auditLoading" @click="passAudit(row)">
                审核通过
              </el-button>
              <el-button link size="small" type="danger" @click="openReject(row)">驳回</el-button>
            </template>
            <el-button
              v-if="mayPickup(row)"
              link
              size="small"
              type="primary"
              @click="openPickup(row)"
            >
              取镜核销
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
      </template>
    </section>

    <el-dialog v-model="shareVisible" title="跨店处方调阅" width="440px">
      <p class="dlg-hint">请顾客在“我的验光”生成 10 位调阅码；授权限当前员工与本店，30 分钟内只读并记录审计。</p>
      <el-input v-model="shareCode" maxlength="10" placeholder="输入 10 位调阅码" @keyup.enter="redeemShare" />
      <el-alert v-if="sharedRx" style="margin-top: 14px" type="success" :closable="false" :title="`已调阅：${sharedRx.recordNo}`" description="当前订单已有处方或状态不允许更换，因此仅完成只读调阅。" />
      <template #footer><el-button @click="shareVisible = false">取消</el-button><el-button type="primary" :loading="shareLoading" @click="redeemShare">验证并调阅</el-button></template>
    </el-dialog>

    <!-- 取镜核销 -->
    <el-dialog v-model="pickupVisible" title="取镜核销" width="380" align-center>
      <p class="dlg-hint">
        订单 <span class="ml-num">{{ pickupTarget?.orderNo }}</span> · 核对顾客身份后，输入顾客现场出示的取镜码。
      </p>
      <el-form
        ref="pickupFormRef"
        :model="pickupForm"
        :rules="pickupRules"
        @submit.prevent
      >
        <el-form-item prop="code">
          <el-input
            v-model="pickupForm.code"
            size="large"
            placeholder="6 位取镜码"
            maxlength="6"
            @keyup.enter="confirmPickup"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pickupVisible = false">取消</el-button>
        <el-button type="primary" :loading="pickupLoading" @click="confirmPickup">确认核销</el-button>
      </template>
    </el-dialog>

    <!-- 订单审核驳回 -->
    <el-dialog v-model="auditVisible" title="驳回订单" width="420" align-center>
      <p class="dlg-hint">
        订单 <span class="ml-num">{{ auditTarget?.orderNo }}</span> 将被驳回并取消，已占用的库存、优惠券与抵扣积分会自动退回。
      </p>
      <el-form ref="auditFormRef" :model="auditForm" :rules="auditRules" @submit.prevent>
        <el-form-item prop="remark">
          <el-input
            v-model="auditForm.remark"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="请填写驳回原因，会写入审核记录并通知顾客"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="auditVisible = false">取消</el-button>
        <el-button type="danger" :loading="auditLoading" @click="confirmReject">确认驳回</el-button>
      </template>
    </el-dialog>

    <!-- 订单详情 -->
    <el-drawer v-model="detailVisible" title="订单详情" size="min(600px, 100vw)">
      <StateBlock v-if="detailLoading" state="loading" />
      <StateBlock v-else-if="detailFailed" state="error" :desc="detailFailed">
        <el-button size="small" @click="loadDetail(detailNo)">重试</el-button>
      </StateBlock>

      <template v-else-if="detail">
        <div class="detail-head">
          <div>
            <h3 class="ml-num">{{ detail.order.orderNo }}</h3>
            <p class="muted"><span class="ml-num">{{ dateTimeText(detail.order.createTime) }}</span> 创建 · {{ detail.order.storeName || '本店' }}</p>
          </div>
          <el-tag :type="elTagType(orderStatusTone(detail.order.status))">
            {{ detail.statusLabel || orderStatus(detail.order.status) }}
          </el-tag>
        </div>

        <section class="block" v-if="mayOpenLab(detail.order) || canCancel || nextStepHint">
          <h4>下一步</h4>
          <div class="ml-row wrap">
            <template v-if="mayAudit(detail.order)">
              <el-button type="primary" size="small" :loading="auditLoading" @click="passAudit(detail.order)">审核通过</el-button>
              <el-button type="danger" plain size="small" @click="openReject(detail.order)">驳回订单</el-button>
            </template>
            <RouterLink v-if="mayOpenLab(detail.order)" class="handoff-link"
              :to="{ path: '/lab', query: { orderNo: detail.order.orderNo } }">打开加工单 →</RouterLink>
            <el-button v-if="mayPickup(detail.order)" type="primary" size="small" @click="openPickup(detail.order)">取镜核销</el-button>
            <el-button v-if="canCancel" type="danger" plain size="small" :loading="cancelLoading" @click="cancelOrder">取消订单</el-button>
          </div>
          <p v-if="nextStepHint" class="muted">{{ nextStepHint }}</p>
        </section>

        <section class="block">
          <h4>金额</h4>
          <div class="kv"><span>应付金额</span><strong class="ml-num">{{ money(detail.order.totalAmount) }}</strong></div>
          <div v-if="detail.order.couponDiscount" class="kv">
            <span>优惠券抵扣</span><strong class="ml-num">-{{ money(detail.order.couponDiscount) }}</strong>
          </div>
          <div v-if="detail.order.pointsUsed" class="kv">
            <span>积分抵扣 <span class="ml-num">{{ detail.order.pointsUsed }}</span> 分</span>
            <strong class="ml-num">-{{ money(detail.order.pointsDiscount) }}</strong>
          </div>
          <div class="kv"><span>获得积分</span><strong class="ml-num">{{ detail.order.pointsEarned ?? 0 }}</strong></div>
        </section>

        <section class="block">
          <h4>订单信息</h4>
          <div class="kv"><span>会员</span><strong>{{ detail.order.memberName || '会员' }}</strong></div>
          <div class="kv"><span>验光单</span><strong>{{ detail.order.prescriptionNo || '未绑定' }}</strong></div>
          <el-alert v-if="canCancel && !detail.order.prescriptionId && (detail.order.requiresPrescription ?? detail.order.lensType === 'CUSTOM')" type="warning" :closable="false" title="支付前须补绑有效处方，请提醒顾客在订单详情选择处方。" />
          <el-button v-if="canRedeem" size="small" plain type="primary" @click="openShare">{{ canOperate && canCancel && !detail.order.prescriptionId ? "跨店处方调阅 / 绑定" : "跨店处方调阅" }}</el-button>
          <div class="kv"><span>镜片类型</span><strong>{{ lensTypeLabel(detail.order.lensType) }}</strong></div>
          <div class="kv"><span>取镜方式</span><strong>{{ pickupTypeLabel(detail.order.pickupType) }}</strong></div>
          <div v-if="detail.order.pickupCode && canOperate && !detail.order.pendingAction && ['PENDING_PICKUP', 'FINISHED'].includes(detail.order.status)" class="kv">
            <span>取镜码</span><strong class="ml-num">{{ detail.order.pickupCode }}</strong>
          </div>
        </section>

        <section class="block">
          <h4>商品明细</h4>
          <el-table v-if="detail.items && detail.items.length" :data="detail.items" size="small">
            <el-table-column prop="skuName" label="SKU" min-width="130" />
            <el-table-column prop="spec" label="规格" min-width="110" />
            <el-table-column label="单价" width="100" align="right">
              <template #default="{ row }"><span class="ml-num">{{ money(row.price) }}</span></template>
            </el-table-column>
            <el-table-column label="数量" width="70" align="center">
              <template #default="{ row }"><span class="ml-num">{{ row.qty }}</span></template>
            </el-table-column>
          </el-table>
          <StateBlock v-else title="没有商品明细" />
        </section>

        <section v-if="detail.audits && detail.audits.length" class="block">
          <h4>审核记录</h4>
          <ol class="timeline">
            <li
              v-for="(item, index) in detail.audits"
              :key="item.id"
              :class="{ last: index === detail.audits.length - 1 }"
            >
              <span class="dot" />
              <div class="body">
                <strong>{{ auditActionLabel(item.action) }}</strong>
                <span class="meta">
                  <span class="ml-num">{{ dateTimeText(item.createTime) }}</span>
                  <template v-if="item.auditorName"> · {{ item.auditorName }}</template>
                </span>
                <p v-if="item.remark" class="remark">{{ item.remark }}</p>
              </div>
            </li>
          </ol>
        </section>

        <section class="block">
          <h4>状态事件</h4>
          <ol v-if="detail.events && detail.events.length" class="timeline">
            <li v-for="(event, index) in detail.events" :key="event.id" :class="{ last: index === detail.events.length - 1 }">
              <span class="dot" />
              <div class="body">
                <strong>{{ event.toStatus ? orderStatus(event.toStatus) : '创建订单' }}</strong>
                <span class="meta">
                  <span class="ml-num">{{ dateTimeText(event.createTime) }}</span>
                  <template v-if="event.operator"> · {{ event.operator }}</template>
                </span>
                <p v-if="event.remark" class="remark">{{ event.remark }}</p>
              </div>
            </li>
          </ol>
          <StateBlock v-else title="暂无状态事件" />
        </section>

      </template>
    </el-drawer>

    <RefundQueue ref="refundQueue" v-model="refundVisible" :allowed="canReviewRefund" :after-review="load" :on-review-error="reconcile" />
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

.block {
  margin-top: var(--ml-gap-4);
}

.block h4 {
  margin: 0 0 var(--ml-gap-2);
  font-size: var(--ml-fs-sm);
  font-weight: 500;
  color: var(--ml-ink-2);
}

.wrap {
  flex-wrap: wrap;
}
</style>
