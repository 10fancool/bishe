<script setup>
import { useRouter } from 'vue-router'
import { useClock, usePolling } from '@ml/ui'
import { paymentSeconds, orderHint, slotStarted, pastCalendarDay, rxBlockReason } from '@ml/shared'
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import RefundDialog from '@/components/RefundDialog.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import {
  money,
  orderStatus,
  orderStatusTone,
  dateText,
  appointmentStatus,
  lensTypeLabel,
  pickupTypeLabel,
  REFUND_REQUEST_STATUSES
} from '@ml/shared'
import { api, session } from '@/session'

const router = useRouter()
const now = useClock()
const orders = ref([])
const busy = computed(() => !!(payingNo.value || confirmingNo.value || cancellingNo.value))
const appointments = ref([])
const stores = ref([])
const page = ref(1)
const pageSize = ref(10)
const ordersTotal = ref(0)
const loading = ref(true)
const failed = ref('')
const payingNo = ref('')
const confirmingNo = ref('')
const cancellingNo = ref('')
const apptBusyId = ref(null)

const refundVisible = ref(false)
const refundTarget = ref(null)
/** 已支付未取镜可退款，已完成可退货；退款审核中不再显示入口 */
function canRefund(order) {
  return !order?.pendingAction && (order?.status === 'FINISHED' || REFUND_REQUEST_STATUSES.includes(order?.status))
}
function openRefund(order) {
  refundTarget.value = order
  refundVisible.value = true
}

const rescheduleVisible = ref(false)
const rescheduleTarget = ref(null)
const rescheduleDate = ref('')
const rescheduleSlots = ref([])
const rescheduleSlotId = ref(null)
const rescheduleLoading = ref(false)
const rescheduleSubmitting = ref(false)

const memberId = computed(() => session.user?.memberId || null)

/** 门店名称优先用接口返回的 storeName，缺失时按 id 映射，避免直接显示「门店 1」 */
function storeNameOf(id) {
  if (!id) return ''
  const found = stores.value.find((s) => Number(s.id) === Number(id))
  return found?.name || ''
}

function storeText(id, name) {
  return name || storeNameOf(id) || `门店 ${id}`
}

/** 连续翻页时丢弃过期响应，避免旧页数据覆盖新页 */
let loadSeq = 0

async function load(silent = false) {
  const seq = ++loadSeq
  if (!silent) loading.value = true
  failed.value = ''
  try {
    const [orderPage, apptList, storeList] = await Promise.all([
      api.order.page({ page: page.value, size: pageSize.value }),
      memberId.value ? api.appointment.my(memberId.value) : Promise.resolve([]),
      api.publicStore.stores()
    ])
    if (seq !== loadSeq) return
    orders.value = Array.isArray(orderPage) ? orderPage : orderPage?.list || []
    ordersTotal.value = Number(orderPage?.total || 0)
    appointments.value = apptList || []
    stores.value = storeList || []
  } catch (e) {
    if (seq !== loadSeq) return
    failed.value = e.message
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

/** 列表里直接支付：省掉「进详情 → 再点支付」一跳，支付后原地刷新状态 */
async function payOrder(order) {
  // 确认框弹出前允许连点，会重复弹框并重复发起支付
  if (busy.value || order.pendingAction || paymentSeconds(order) <= 0) return
  confirmingNo.value = order.orderNo
  if (order.prescriptionId) {
    try {
      const record = await api.optometry.detail(order.prescriptionId)
      if (rxBlockReason(record)) {
        ElMessage.warning(rxBlockReason(record))
        confirmingNo.value = ""
        return router.push("/orders/" + order.orderNo)
      }
    } catch (e) {
      confirmingNo.value = ""
      ElMessage.error(e.message)
      return
    }
  }
  try {
    await ElMessageBox.confirm(
      `演示环境不产生真实扣款。确认支付订单 ${order.orderNo}，应付 ${money(order.totalAmount)}？`,
      '确认支付',
      { confirmButtonText: '确认支付', cancelButtonText: '取消', type: 'warning' }
    )
  } catch {
    confirmingNo.value = ''
    return
  }
  payingNo.value = order.orderNo
  confirmingNo.value = ''
  try {
    if (paymentSeconds(order) <= 0) return await load(true)
    await api.order.pay(order.orderNo)
    await load(true)
  } catch (e) {
    if (e.accepted) ElMessage.info(e.message)
    else ElMessage.error(e.message)
    if (e.code === 409 || e.accepted || !e.code) await load(true)
    if (e.accepted || e.message.includes('处方')) router.push('/orders/' + order.orderNo)
  } finally {
    payingNo.value = ''
  }
}

function tagTypeOf(status) {
  const tone = orderStatusTone(status)
  return ['success', 'warning', 'danger', 'info'].includes(tone) ? tone : 'info'
}

const ORDER_GROUPS = [
  { key: 'AUDIT', label: '待审核', statuses: ['PENDING_AUDIT'] },
  { key: 'PAY', label: '待支付', statuses: ['PENDING_PAY'] },
  { key: 'LAB', label: '加工中', statuses: ['PENDING_LAB', 'LAB', 'PENDING_QC'] },
  { key: 'PICKUP', label: '待取镜', statuses: ['PENDING_PICKUP'] },
  { key: 'FINISHED', label: '已完成', statuses: ['FINISHED'] },
  { key: 'AFTER_SALES', label: '售后', statuses: ['REFUND_REQUESTED', 'REFUNDED'] },
  { key: 'CANCELLED', label: '已取消', statuses: ['CANCELLED'] }
]
const orderGroups = computed(() => {
  const groups = ORDER_GROUPS.map((group) => ({
    ...group,
    items: orders.value.filter((order) => group.statuses.includes(order.status))
  }))
  const known = new Set(ORDER_GROUPS.flatMap((group) => group.statuses))
  const other = orders.value.filter((order) => !known.has(order.status))
  if (other.length) groups.push({ key: 'OTHER', label: '其他', statuses: [], items: other })
  return groups.filter((group) => group.items.length)
})

/** 未支付订单可自助取消：后端 release 库存、退回券与积分 */
async function cancelOrder(order) {
  if (busy.value || order.pendingAction) return
  cancellingNo.value = order.orderNo
  try {
    await ElMessageBox.confirm(
      `确认取消订单 ${order.orderNo}？锁定的库存、优惠券与抵扣积分会立即释放。`,
      '取消订单',
      { confirmButtonText: '确认取消', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch {
    cancellingNo.value = ''
    return
  }
  try {
    await api.order.advance(order.orderNo, 'CANCELLED')
    ElMessage.success('订单已取消')
    await load(true)
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await load(true)
  } finally {
    cancellingNo.value = null
  }
}

async function cancelAppointment(a) {
  if (apptBusyId.value) return
  apptBusyId.value = a.id
  try {
    await ElMessageBox.confirm(
      `确认取消 ${a.appointDate} ${a.startTime} 的验光预约？号源会释放给其他顾客。`,
      '取消预约',
      { confirmButtonText: '确认取消', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch {
    apptBusyId.value = null
    return
  }
  try {
    await api.appointment.cancel(a.id, memberId.value)
    ElMessage.success('预约已取消')
    await load(true)
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await load(true)
  } finally {
    apptBusyId.value = null
  }
}

async function openReschedule(a) {
  rescheduleTarget.value = a
  rescheduleDate.value = String(a.appointDate || '').slice(0, 10)
  rescheduleSlotId.value = null
  rescheduleVisible.value = true
  await loadRescheduleSlots()
}

let slotSeq = 0
async function loadRescheduleSlots() {
  const seq = ++slotSeq
  rescheduleSlotId.value = null
  if (!rescheduleTarget.value || !rescheduleDate.value) return
  rescheduleLoading.value = true
  rescheduleSlots.value = []
  try {
    const list = await api.publicStore.slots(
      rescheduleTarget.value.optometristId,
      rescheduleDate.value
    )
    if (seq !== slotSeq) return
    rescheduleSlots.value = (list || []).filter(s => s.state === 'AVAILABLE' && s.id !== rescheduleTarget.value.slotId && !slotStarted(rescheduleDate.value, s.startTime))
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    if (seq === slotSeq) rescheduleLoading.value = false
  }
}

async function submitReschedule() {
  if (!rescheduleTarget.value || !rescheduleSlotId.value || rescheduleSubmitting.value) return
  rescheduleSubmitting.value = true
  try {
    await api.appointment.reschedule(rescheduleTarget.value.id, {
      slotId: rescheduleSlotId.value,
      reason: '顾客自助改期'
    })
    ElMessage.success('改期成功')
    rescheduleVisible.value = false
    await load(true)
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await load(true)
    await loadRescheduleSlots()
  } finally {
    rescheduleSubmitting.value = false
  }
}

onMounted(() => load())
usePolling(() => !loading.value && !failed.value && !busy.value && orders.value.some(o => o.pendingAction || (o.status === 'PENDING_PAY' && paymentSeconds(o) === 0)), () => load(true))
</script>

<template>
  <div class="ml-scope-customer">
    <RefundDialog v-model="refundVisible" :api="api" :order="refundTarget" @submitted="load()" />
    <TopBar />
    <div class="wrap">
      <h1>我的订单</h1>

      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load()">重试</el-button>
      </StateBlock>

      <template v-else>
        <h2 class="section">配镜订单</h2>
        <StateBlock v-if="orders.length === 0" title="还没有订单">
          <RouterLink to="/shop"><el-button size="small">去选镜</el-button></RouterLink>
        </StateBlock>

        <div v-else>
          <div v-for="group in orderGroups" :key="group.key" class="order-group">
            <h3 class="group-title">{{ group.label }} <span class="ml-num">{{ group.items.length }}</span></h3>
            <div class="list">
            <article v-for="o in group.items" :key="o.orderNo" class="row">
              <RouterLink :to="`/orders/${o.orderNo}`" class="left">
                <strong class="ml-num">{{ o.orderNo }}</strong>
                <span class="meta">
                  {{ dateText(o.createTime) }} · {{ lensTypeLabel(o.lensType) }} ·
                  {{ pickupTypeLabel(o.pickupType) }} · {{ storeText(o.storeId, o.storeName) }}
                </span>
                <span v-if="orderHint(o, now)" class="meta">{{ orderHint(o, now) }}</span>
              </RouterLink>
              <el-tag :type="tagTypeOf(o.status)" effect="light" round>{{ orderStatus(o.status) }}</el-tag>
              <span class="amount ml-num">{{ money(o.totalAmount) }}</span>
              <div class="actions">
                <el-button
                  v-if="o.status === 'PENDING_PAY'"
                  type="primary"
                  plain
                  size="small"
                  :loading="payingNo === o.orderNo"
                  :disabled="busy || !!o.pendingAction || !(paymentSeconds(o, now) > 0)"
                  @click="o.prescriptionId ? payOrder(o) : router.push('/orders/' + o.orderNo)"
                >
                  {{ o.prescriptionId ? "去支付" : "核对处方与支付" }}
                </el-button>
                <el-button
                  v-if="['PENDING_AUDIT', 'PENDING_PAY'].includes(o.status)"
                  size="small"
                  :loading="cancellingNo === o.orderNo"
                  :disabled="busy || !!o.pendingAction"
                  @click="cancelOrder(o)"
                >
                  取消订单
                </el-button>
                <el-button v-if="canRefund(o)" size="small" @click="openRefund(o)">
                  {{ o.status === 'FINISHED' ? '申请退货' : '申请退款' }}
                </el-button>
                <RouterLink :to="`/orders/${o.orderNo}`">
                  <el-button size="small">详情</el-button>
                </RouterLink>
              </div>
            </article>
            </div>
          </div>

          <div v-if="ordersTotal > pageSize" class="pager">
            <el-pagination
              v-model:current-page="page"
              :page-size="pageSize"
              :total="ordersTotal"
              layout="prev, pager, next"
              size="small"
              @current-change="load(true)"
            />
          </div>
        </div>

        <h2 class="section">我的预约</h2>
        <StateBlock v-if="appointments.length === 0" title="暂无预约">
          <RouterLink to="/booking"><el-button size="small">去预约</el-button></RouterLink>
        </StateBlock>

        <div v-else class="list">
          <article v-for="a in appointments" :key="a.id" class="row">
            <div class="left">
              <strong class="ml-num">{{ a.appointDate }} {{ a.startTime }}</strong>
              <span class="meta">预约号 <span class="ml-num">{{ a.appointmentNo }}</span> · {{ storeText(a.storeId, a.storeName) }}</span>
            </div>
            <span class="status appt">{{ appointmentStatus(a.status) }}</span>
            <span />
            <div class="actions">
              <template v-if="a.status === 'BOOKED' && !slotStarted(a.appointDate, a.startTime, now)">
                <el-button size="small" :disabled="Boolean(apptBusyId)" @click="openReschedule(a)">
                  改期
                </el-button>
                <el-button
                  size="small"
                  :loading="apptBusyId === a.id"
                  :disabled="Boolean(apptBusyId) && apptBusyId !== a.id"
                  @click="cancelAppointment(a)"
                >
                  取消
                </el-button>
              </template>
            </div>
          </article>
        </div>
      </template>

      <el-dialog v-model="rescheduleVisible" title="预约改期" width="min(460px, 94vw)" destroy-on-close>
        <div v-if="rescheduleTarget" class="rs">
          <p class="meta">
            当前：{{ rescheduleTarget.appointDate }} {{ rescheduleTarget.startTime }}
            · {{ storeText(rescheduleTarget.storeId, rescheduleTarget.storeName) }}
          </p>
          <div class="field">
            <span>改到</span>
            <el-date-picker
              v-model="rescheduleDate" :disabled-date="pastCalendarDay"
              type="date"
              value-format="YYYY-MM-DD"
              :clearable="false"
              @change="loadRescheduleSlots"
            />
          </div>
          <StateBlock v-if="rescheduleLoading" state="loading" />
          <div v-else class="slot-list">
            <el-radio-group v-if="rescheduleSlots.length" v-model="rescheduleSlotId">
              <el-radio v-for="s in rescheduleSlots" :key="s.id" :value="s.id" border>
                {{ s.startTime }} - {{ s.endTime }}
              </el-radio>
            </el-radio-group>
            <p v-else class="meta">当天暂无可改期的号源，请换个日期</p>
          </div>
        </div>
        <template #footer>
          <el-button @click="rescheduleVisible = false">取消</el-button>
          <el-button
            type="primary"
            :loading="rescheduleSubmitting"
            :disabled="!rescheduleSlotId"
            @click="submitReschedule"
          >
            确认改期
          </el-button>
        </template>
      </el-dialog>
    </div>
  </div>
</template>

<style scoped>
.wrap {
  max-width: 900px;
  margin: 0 auto;
  padding: var(--ml-gap-5);
}

h1 {
  margin: 0;
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
  margin-bottom: var(--ml-gap-5);
}

.list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.order-group + .order-group { margin-top: 18px; }
.group-title {
  display: flex; align-items: center; gap: 8px; margin: 0 0 10px;
  font-size: var(--ml-fs-sm); font-weight: 600; color: var(--ml-ink-2);
}
.group-title .ml-num {
  display: inline-grid; place-items: center; min-width: 22px; height: 20px; padding: 0 6px;
  border-radius: 999px; background: var(--ml-brand-soft); color: var(--ml-brand); font-size: 12px;
}

.section {
  margin: var(--ml-gap-5) 0 var(--ml-gap-3);
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.section:first-of-type {
  margin-top: 0;
}

.row {
  display: grid;
  grid-template-columns: 1fr auto auto auto;
  align-items: center;
  gap: var(--ml-gap-4);
  padding: var(--ml-gap-4);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius);
}

.left {
  display: flex;
  flex-direction: column;
  gap: 4px;
  text-decoration: none;
  color: inherit;
}

.left strong {
  transition: color var(--ml-fast) var(--ml-ease);
}

.left:hover strong {
  color: var(--ml-brand);
}

.meta {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.amount {
  font-weight: 500;
}

.actions {
  display: flex;
  gap: 8px;
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: var(--ml-gap-4);
}

.status.appt {
  font-size: var(--ml-fs-sm);
  padding: 4px 12px;
  border-radius: var(--ml-radius-pill);
  background: var(--ml-surface-2);
  color: var(--ml-ink-2);
}

.rs {
  display: flex;
  flex-direction: column;
  gap: var(--ml-gap-3);
}

.field {
  display: flex;
  align-items: center;
  gap: var(--ml-gap-3);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.slot-list :deep(.el-radio-group) {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
@media (max-width: 720px) {
  .wrap { padding: 14px; }
  .row { grid-template-columns: minmax(0, 1fr) auto; gap: 10px; overflow-wrap: anywhere; }
  .actions { grid-column: 1 / -1; flex-wrap: wrap; }
  .actions :deep(.el-button) { margin: 0; }
}
</style>
