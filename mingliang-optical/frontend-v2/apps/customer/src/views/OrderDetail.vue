<script setup>
import { useClock, usePolling } from '@ml/ui'
import { paymentSeconds, orderHint, rxBlockReason, todayText } from '@ml/shared'
import { computed, watch, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import RefundDialog from '@/components/RefundDialog.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import {
  auditActionLabel,
  money,
  orderStatus,
  orderStatusTone,
  dateTimeText,
  itemSpecLabel,
  lensTypeLabel,
  pickupTypeLabel,
  REFUND_REQUEST_STATUSES,
  refundStatus,
  refundType
} from '@ml/shared'
import { api } from '@/session'

const route = useRoute()
const detail = ref(null)
const loading = ref(true)
const failed = ref('')
const paying = ref(false)
const confirming = ref(false)
const refreshing = ref(false)
const cancelling = ref(false)

const order = computed(() => detail.value?.order || null)
const items = computed(() => detail.value?.items || [])
const events = computed(() => detail.value?.events || [])
const audits = computed(() => detail.value?.audits || [])
const refunds = computed(() => refundRecords.value || [])
const refundRecords = ref([])
const refundVisible = ref(false)
/** 已支付未取镜可退款，已完成可退货；审核中不重复申请 */
const canRefund = computed(
  () => !order.value?.pendingAction && (order.value?.status === 'FINISHED'
    || REFUND_REQUEST_STATUSES.includes(order.value?.status))
)
const refundButtonText = computed(
  () => (order.value?.status === 'FINISHED' ? '申请退货 / 售后' : '申请退款')
)
const pendingRefund = computed(
  () => refunds.value.find((item) => item.status === 'PENDING') || null
)

/** 最近一次被驳回的审核记录：订单被驳回后会转「已取消」，这里把原因展示出来 */
const rejectedAudit = computed(() => {
  if (order.value?.status !== 'CANCELLED') return null
  return [...audits.value].reverse().find((item) => item.action === 'REJECT') || null
})

const statusLabel = computed(() => orderStatus(order.value?.status))
const statusTagType = computed(() => tagTypeOf(orderStatusTone(order.value?.status)))

const now = useClock()
const prescriptions = ref([])
const rxFailed = ref('')
const selectedRx = ref(null)
const binding = ref(false)
const bound = computed(() => prescriptions.value.find(r => r.id === order.value?.prescriptionId))
const unpaid = computed(() => ['PENDING_AUDIT', 'PENDING_PAY'].includes(order.value?.status))
const rxIssue = computed(() => {
  const o = order.value
  if (!o || !unpaid.value) return ''
  if (o.prescriptionId) return rxFailed.value || rxBlockReason(bound.value, todayText(0, now.value))
  return (o.requiresPrescription ?? (o.lensType === 'CUSTOM' || items.value.some(i => i.category === 'LENS'))) || required.value
    ? '请先绑定有效处方' : ''
})
const required = ref(false)
const busy = computed(() => paying.value || confirming.value || cancelling.value || binding.value)
const canPay = computed(() => order.value?.status === 'PENDING_PAY' && !order.value.pendingAction &&
  paymentSeconds(order.value, now.value) > 0 && !rxIssue.value)
const waitingAudit = computed(() => order.value?.status === 'PENDING_AUDIT')
const canCancel = computed(() => unpaid.value && !order.value?.pendingAction)

async function bind() {
  if (busy.value || !canCancel.value || !selectedRx.value) return
  binding.value = true
  try {
    await api.order.bindPrescription(order.value.orderNo, selectedRx.value)
    selectedRx.value = null
    await load(true)
    ElMessage.success('处方已绑定')
  } catch (e) {
    await reconcile(e)
  } finally { binding.value = false }
}

async function reconcile(e) {
  if (e.code === 409 && e.message.includes('绑定有效')) required.value = true
  if (e.accepted) ElMessage.info(e.message)
  else ElMessage.error(e.message)
  if (e.code === 409 || e.accepted || !e.code) await load(true)
}

/** 取镜码在待取镜 / 已完成两个状态展示 */
const showPickupCode = computed(
  () => Boolean(order.value?.pickupCode) && ['PENDING_PICKUP', 'FINISHED'].includes(order.value?.status)
)

const pickupStatusText = computed(() => {
  const code = order.value?.pickupStatus
  if (code === 'PICKED') return '已取镜'
  if (code === 'WAITING') return '待取镜'
  return code || '—'
})

/** 商品合计 = 实付 + 券抵扣 + 积分抵扣，订单表只存净额，这里反推原始金额 */
const goodsAmount = computed(() => {
  const o = order.value
  if (!o) return 0
  return (
    Number(o.totalAmount || 0) + Number(o.couponDiscount || 0) + Number(o.pointsDiscount || 0)
  )
})

let seq = 0
const refundFailed = ref(false)
async function load(silent = false, polling = false) {
  const id = ++seq
  if (!silent) loading.value = true
  failed.value = ''
  try {
    const data = await api.order.detail(route.params.orderNo)
    if (id !== seq) return
    // 轮询只读订单，版本或状态变化后再查售后与处方。
    const before = order.value
    if (polling && before && data?.order && before.version === data.order.version &&
      before.status === data.order.status && before.pendingAction === data.order.pendingAction &&
      before.prescriptionId === data.order.prescriptionId) return
    const refundList = await api.order.refunds(route.params.orderNo).catch(() => null)
    if (id !== seq) return
    let records = []
    let failure = ''
    if (data?.order?.prescriptionId || ['PENDING_AUDIT', 'PENDING_PAY'].includes(data?.order?.status)) {
      try { records = await api.optometry.mine() || [] } catch { failure = '处方暂时无法核对，请重试' }
    }
    if (id !== seq) return
    prescriptions.value = records
    rxFailed.value = failure
    if (!records.some(r => r.id === selectedRx.value && !rxBlockReason(r))) selectedRx.value = null
    detail.value = data
    refundFailed.value = !Array.isArray(refundList)
    refundRecords.value = Array.isArray(refundList) ? refundList : []
  } catch (e) {
    if (id !== seq) return
    failed.value = e.message
    detail.value = null
  } finally {
    if (id === seq) loading.value = false
  }
}

async function pay() {
  const current = order.value
  // 确认框弹出前允许连点，会重复弹框并可能并发发起支付
  if (!current || !canPay.value || busy.value) return
  confirming.value = true
  try {
    await ElMessageBox.confirm(
      `演示环境不产生真实扣款。确认支付订单 ${current.orderNo}，应付 ${money(current.totalAmount)}？支付后订单进入「待加工」，并生成取镜码。`,
      '确认支付',
      { confirmButtonText: '确认支付', cancelButtonText: '取消', type: 'warning' }
    )
  } catch {
    confirming.value = false
    return
  }
  confirming.value = false
  if (!canPay.value || paymentSeconds(current) <= 0 || current.orderNo !== order.value?.orderNo) return load(true)
  paying.value = true
  try {
    await api.order.pay(current.orderNo)
    await load(true)
    if (order.value?.payTime) ElMessage.success('支付成功')
  } catch (e) {
    await reconcile(e)
  } finally {
    paying.value = false
  }
}

async function refresh() {
  refreshing.value = true
  try {
    await load(true)
  } finally {
    refreshing.value = false
  }
}

async function cancelOrder() {
  const current = order.value
  if (!current || !canCancel.value || busy.value) return
  cancelling.value = true
  try {
    await ElMessageBox.confirm(
      `确认取消订单 ${current.orderNo}？锁定的库存、优惠券与抵扣积分会立即释放。`,
      '取消订单',
      { confirmButtonText: '确认取消', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch {
    cancelling.value = false
    return
  }
  try {
    await api.order.advance(current.orderNo, 'CANCELLED')
    ElMessage.success('订单已取消')
    await load(true)
  } catch (e) {
    await reconcile(e)
  } finally {
    cancelling.value = false
  }
}

function tagTypeOf(tone) {
  return ['success', 'warning', 'danger', 'info'].includes(tone) ? tone : 'info'
}

watch(() => route.params.orderNo, () => {
  required.value = false
  selectedRx.value = null
  detail.value = null
  load()
}, { immediate: true })
usePolling(() => !busy.value && !refreshing.value && !loading.value && (order.value?.pendingAction || waitingAudit.value || (canCancel.value && paymentSeconds(order.value) === 0)), () => load(true, true))
</script>

<template>
  <div class="ml-scope-customer">
    <RefundDialog v-model="refundVisible" :api="api" :order="order" @submitted="load(true)" />
    <TopBar />
    <div class="wrap">
      <RouterLink to="/orders" class="back">← 返回订单列表</RouterLink>

      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load()">重试</el-button>
      </StateBlock>
      <StateBlock
        v-else-if="!order"
        state="empty"
        title="订单不存在"
        desc="订单可能已被删除，或你没有查看该订单的权限"
      >
        <RouterLink to="/orders"><el-button size="small">返回订单列表</el-button></RouterLink>
      </StateBlock>

      <template v-else>
        <header class="head">
          <div>
            <h1 class="ml-num">{{ order.orderNo }}</h1>
            <p class="sub"><span class="ml-num">{{ dateTimeText(order.createTime) }}</span> 下单</p>
          </div>
          <el-tag :type="statusTagType" effect="light" size="large" round>{{ statusLabel }}</el-tag>
        </header>

        <section v-if="order.pendingAction" class="notice">
          <strong>{{ orderHint(order, now) }}</strong>
          <el-button :loading="refreshing" @click="refresh">刷新状态</el-button>
        </section>
        <section v-if="canCancel && (rxIssue || !order.prescriptionId)" class="panel">
          <h2>验光处方</h2>
          <p>{{ rxIssue || (order.requiresPrescription === false ? '这笔订单无需绑定处方，可按需选择。' : '含镜片的订单需在支付前绑定处方') }}</p>
          <el-button v-if="rxFailed" @click="refresh">重新读取处方</el-button>
          <template v-else>
            <el-select v-model="selectedRx" placeholder="选择可用处方" style="width: min(100%, 300px)">
              <el-option v-for="rx in prescriptions" :key="rx.id" :value="rx.id"
                :disabled="!!rxBlockReason(rx)" :label="[rx.recordNo, rx.examDate, rxBlockReason(rx)].filter(Boolean).join(' · ')" />
            </el-select>
            <el-button :loading="binding" :disabled="busy || !selectedRx" @click="bind">确认绑定</el-button>
            <RouterLink to="/booking">预约验光</RouterLink>
          </template>
        </section>
        <section v-if="order.status === 'PENDING_PAY' && !order.pendingAction" class="pay-card">
          <div class="pay-info">
            <strong class="pay-amount ml-num">{{ money(order.totalAmount) }}</strong>
            <span class="pay-hint">{{ orderHint(order, now) }}</span>
            <span v-if="order.payDeadline" class="pay-hint">截止 {{ dateTimeText(order.payDeadline) }}（上海时间）</span>
          </div>
          <el-button type="primary" size="large" :loading="paying" :disabled="busy || !canPay" @click="pay">
            立即支付（模拟）
          </el-button>
          <el-button size="large" :disabled="busy" :loading="cancelling" @click="cancelOrder">取消订单</el-button>
        </section>

        <section v-else-if="waitingAudit && !order.pendingAction" class="notice">
          <strong>订单已提交，等待门店审核</strong>
          <el-button size="small" :loading="refreshing" @click="refresh">刷新状态</el-button>
          <el-button size="small" :disabled="busy" :loading="cancelling" @click="cancelOrder">取消订单</el-button>
        </section>

        <section v-if="rejectedAudit" class="notice notice-danger">
          <div>
            <strong>订单未通过门店审核</strong>
            <p>原因：{{ rejectedAudit.remark || '未填写原因' }}</p>
            <p>库存、优惠券与积分已退回，可重新下单。</p>
          </div>
        </section>

        <!-- 取镜码：支付后即可看到，到店核销凭它 -->
        <section v-if="showPickupCode" class="code-card">
          <div class="code-head">
            <h2>取镜码</h2>
            <el-tag :type="order.status === 'FINISHED' ? 'success' : 'warning'" effect="light" round>
              {{ pickupStatusText }}
            </el-tag>
          </div>
          <p class="code ml-num">{{ order.pickupCode }}</p>
          <p class="code-tip">到店出示取镜码，并核对手机号后四位</p>
          <p v-if="order.status === 'FINISHED'" class="code-meta">
            取镜时间：<span class="ml-num">{{ dateTimeText(order.finishTime || order.pickupTime) }}</span>
          </p>
          <p v-else class="code-meta">预计取镜：<span class="ml-num">{{ dateTimeText(order.expectTime) }}</span></p>
        </section>

        <section class="panel">
          <h2>金额</h2>
          <div class="line">
            <span>商品合计</span><strong class="ml-num">{{ money(goodsAmount) }}</strong>
          </div>
          <div v-if="Number(order.couponDiscount) > 0" class="line">
            <span>优惠券</span>
            <strong class="ml-num discount">-{{ money(order.couponDiscount) }}</strong>
          </div>
          <div v-if="Number(order.pointsDiscount) > 0" class="line">
            <span>积分抵扣（<span class="ml-num">{{ order.pointsUsed }}</span> 分）</span>
            <strong class="ml-num discount">-{{ money(order.pointsDiscount) }}</strong>
          </div>
          <div class="line total">
            <span>{{ unpaid ? '应付' : order.payTime ? '实付' : '订单金额' }}</span>
            <strong class="ml-num">{{ money(order.totalAmount) }}</strong>
          </div>
        </section>

        <section v-if="refundFailed" class="notice">售后记录暂时无法读取 <el-button :loading="refreshing" @click="refresh">重试</el-button></section>
        <section v-else-if="canRefund || refunds.length" class="panel">
          <h2>退款 / 退货</h2>
          <p v-if="order.status === 'REFUNDED'">{{ orderHint(order) }}</p>
          <p v-else-if="refunds.some(r => r.status === 'APPROVED')">审核已通过，退款完成后订单将显示已退款。</p>
          <div v-if="pendingRefund" class="notice notice-refund">
            <div>
              <strong>{{ refundType(pendingRefund.type) }}申请审核中</strong>
              <p>原因：{{ pendingRefund.reason }} · 提交于 {{ dateTimeText(pendingRefund.createTime) }}</p>
            </div>
          </div>
          <div v-for="item in refunds" :key="item.id" class="line">
            <span>
              {{ refundType(item.type) }} · {{ refundStatus(item.status) }}
              <template v-if="item.reviewedByName"> · {{ item.reviewedByName }}</template>
            </span>
            <strong class="ml-num">{{ dateTimeText(item.reviewTime || item.createTime) }}</strong>
          </div>
          <p v-if="refunds.length && refunds[0]?.reviewRemark" class="empty">
            审核意见：{{ refunds[0].reviewRemark }}
          </p>
          <el-button v-if="canRefund && !pendingRefund" type="warning" plain @click="refundVisible = true">
            {{ refundButtonText }}
          </el-button>
        </section>

        <section class="panel">
          <h2>订单信息</h2>
          <p>原单处方 {{ order.prescriptionNo || bound?.recordNo || (order.prescriptionId ? "#" + order.prescriptionId : "未绑定") }} {{ bound?.superseded ? "（已更正，保留原记录）" : "" }}</p>
          <p v-if="order.cancelReason">取消原因 {{ order.cancelReason }}</p>
          <div class="grid">
            <div><span class="k">镜片类型</span><strong>{{ lensTypeLabel(order.lensType) }}</strong></div>
            <div><span class="k">取镜方式</span><strong>{{ pickupTypeLabel(order.pickupType) }}</strong></div>
            <div><span class="k">取镜门店</span><strong>{{ order.storeName || `门店 ${order.storeId}` }}</strong></div>
            <div><span class="k">支付时间</span><strong class="ml-num">{{ dateTimeText(order.payTime) }}</strong></div>
            <div><span class="k">预计取镜</span><strong class="ml-num">{{ dateTimeText(order.expectTime) }}</strong></div>
            <div>
              <span class="k">取镜状态</span><strong>{{ order.pickupCode ? pickupStatusText : '—' }}</strong>
            </div>
            <div v-if="Number(order.pointsEarned) > 0">
              <span class="k">本单奖励积分</span>
              <strong class="ml-num">+{{ order.pointsEarned }}</strong>
            </div>
          </div>
        </section>

        <section class="panel">
          <h2>配镜明细</h2>
          <div v-if="items.length === 0" class="empty">暂无商品明细</div>
          <div v-for="it in items" :key="it.id" class="item">
            <div class="item-main">
              <strong>{{ it.skuName || `SKU #${it.skuId}` }}</strong>
              <span class="meta">{{ itemSpecLabel(it.skuName, it.spec) }}</span>
            </div>
            <span class="qty ml-num">×{{ it.qty }}</span>
            <span class="ml-num">{{ money(it.price) }}</span>
          </div>
        </section>

        <section v-if="audits.length" class="panel">
          <h2>门店审核</h2>
          <div v-for="item in audits" :key="item.id" class="line">
            <span>
              {{ auditActionLabel(item.action) }}
              <template v-if="item.auditorName"> · {{ item.auditorName }}</template>
            </span>
            <strong class="ml-num">{{ dateTimeText(item.createTime) }}</strong>
          </div>
          <p v-if="audits[audits.length - 1]?.remark" class="empty">
            审核意见：{{ audits[audits.length - 1].remark }}
          </p>
        </section>

        <section class="panel">
          <h2>进度</h2>
          <ol v-if="events.length" class="timeline">
            <li
              v-for="(ev, idx) in events"
              :key="ev.id"
              :class="{ last: idx === events.length - 1 }"
            >
              <span class="dot" />
              <div class="body">
                <strong>
                  <template v-if="ev.fromStatus">{{ orderStatus(ev.fromStatus) }} → </template>
                  {{ orderStatus(ev.toStatus) }}
                </strong>
                <span class="meta">
                  <span class="ml-num">{{ dateTimeText(ev.createTime) }}</span>
                  <template v-if="ev.operator"> · {{ ev.operator }}</template>
                </span>
                <p v-if="ev.remark" class="remark">{{ ev.remark }}</p>
              </div>
            </li>
          </ol>
          <p v-else class="empty">暂无进度记录</p>
        </section>
      </template>
    </div>
  </div>
</template>

<style scoped>
.wrap {
  max-width: 760px;
  margin: 0 auto;
  padding: var(--ml-gap-5);
}

.back {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
  text-decoration: none;
}

.back:hover {
  color: var(--ml-brand);
}

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin: var(--ml-gap-4) 0 var(--ml-gap-5);
}

h1 {
  margin: 0;
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.sub {
  margin: 6px 0 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.pay-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  padding: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
  border: 1px solid var(--ml-brand-line);
  border-radius: var(--ml-radius-lg);
  background: linear-gradient(135deg, var(--ml-brand-soft), var(--ml-surface));
  box-shadow: var(--ml-shadow-1);
}

.pay-info {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.pay-amount {
  font-size: var(--ml-fs-2xl);
  font-weight: 600;
  color: var(--ml-ink);
}

.pay-hint {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.notice {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  padding: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
  border-radius: var(--ml-radius-lg);
  background: var(--ml-warning-soft);
  color: var(--ml-warning);
  font-size: var(--ml-fs-sm);
}

.notice strong {
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.notice p {
  margin: 4px 0 0;
}

.notice-refund {
  margin-bottom: var(--ml-gap-3);
  border: 1px solid var(--ml-line);
  background: var(--ml-brand-soft);
}

.notice-danger {
  background: var(--ml-danger-soft);
  color: var(--ml-danger);
}

.code-card {
  padding: var(--ml-gap-5);
  margin-bottom: var(--ml-gap-4);
  border: 1px solid var(--ml-brand-line);
  border-radius: var(--ml-radius-lg);
  background: var(--ml-surface);
  text-align: center;
  box-shadow: var(--ml-shadow-2);
}

.code-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--ml-gap-3);
}

.code-head h2 {
  margin: 0;
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.code {
  margin: var(--ml-gap-3) 0 6px;
  font-size: 44px;
  font-weight: 600;
  letter-spacing: 0.18em;
  color: var(--ml-brand);
}

.code-tip {
  margin: 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.code-meta {
  margin: var(--ml-gap-3) 0 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.panel {
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  padding: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
}

.panel h2 {
  margin: 0 0 var(--ml-gap-3);
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.line {
  display: flex;
  justify-content: space-between;
  padding: 6px 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.line .discount {
  color: var(--ml-danger);
}

.line.total {
  border-top: 1px solid var(--ml-line);
  margin-top: 6px;
  padding-top: 10px;
}

.line.total strong {
  font-size: var(--ml-fs-lg);
  color: var(--ml-ink);
}

.grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--ml-gap-3);
}

.grid > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  background: var(--ml-surface-2);
  border-radius: var(--ml-radius);
}

.k {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.grid strong {
  font-size: var(--ml-fs-sm);
  font-weight: 500;
}

.item {
  display: grid;
  grid-template-columns: 1fr auto auto;
  gap: var(--ml-gap-3);
  align-items: center;
  padding: 10px 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
  border-bottom: 1px solid var(--ml-line);
}

.item:last-child {
  border-bottom: none;
}

.item-main {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.item-main strong {
  font-weight: 500;
  color: var(--ml-ink);
}

.item .meta {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.timeline {
  list-style: none;
  margin: 0;
  padding: 0 0 0 6px;
}

.timeline li {
  position: relative;
  padding: 0 0 var(--ml-gap-4) 20px;
  border-left: 1px solid var(--ml-line);
}

.timeline li.last {
  border-left-color: transparent;
  padding-bottom: 0;
}

.dot {
  position: absolute;
  left: -4px;
  top: 4px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--ml-brand);
}

.body strong {
  font-size: var(--ml-fs-sm);
  font-weight: 500;
}

.meta {
  display: block;
  margin-top: 3px;
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.remark {
  margin: 4px 0 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.empty {
  margin: 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}
@media (max-width: 640px) {
  .wrap { padding: 14px; overflow-wrap: anywhere; }
  .head, .pay-card, .notice { flex-wrap: wrap; gap: 12px; }
  .panel { padding: 14px; }
}
</style>
