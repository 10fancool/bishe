<script setup>
import { useClock } from '@ml/ui'
import { useOrderStock } from '@ml/ui/useOrderStock.js'
import { rxBlockReason, todayText } from '@ml/shared'
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import {
  money,
  dateText,
  couponType,
  lensTypeLabel,
  pickupTypeLabel,
  LENS_TYPES,
  PICKUP_TYPES
} from '@ml/shared'
import { api, session } from '@/session'
import { cart, cartCount, updateQty, removeItem, clearCart } from '@/cart'
import { useCheckoutPricing } from '@ml/composables'
import { resolveStoreId, selectStore, selectedStoreId } from '@/storePref'

const router = useRouter()

const submitting = ref(false)
const now = useClock(10000)
const confirming = ref(false)

const stores = ref([])
// 与顶栏、选镜页共用当前门店，避免结算页还停在上一个门店
const storeId = selectedStoreId
const storesLoading = ref(true)
const storesError = ref('')

const rxList = ref([])
const rxId = ref(null)
const rxError = ref('')
const rxLoading = ref(false)

const rx = computed(
  () => rxList.value.find((r) => Number(r.id) === Number(rxId.value)) || null
)

const usableRxList = computed(() => rxList.value.filter((r) => !rxBlockReason(r)))

const lensType = ref('STOCK')
const stock = useOrderStock(api, storeId, () => cart.items, lensType)
const { catalog, requiresPrescription, problem: stockProblem, error: stockError, refresh: refreshStock } = stock
const pickupType = ref('STORE')

const member = ref(null)
const memberLoading = ref(false)
const memberError = ref('')
const coupons = ref([])
const couponsLoading = ref(false)
const couponsError = ref('')

const memberId = computed(() => session.user?.memberId || null)

const currentStore = computed(
  () => stores.value.find((s) => Number(s.id) === Number(storeId.value)) || null
)

const unitPrice = (item) => Number(catalog.value.get(Number(item.skuId))?.price ?? item.price ?? 0)
const { memberPoints, goodsTotal, selectedCouponId, pointsToUse, couponDiscount, pointsDiscount,
  maxUsablePoints, payableAmount, couponOptions } = useCheckoutPricing({ member, coupons, now, getItems: () => cart.items, unitPrice })

const canSubmit = computed(
  () =>
    Boolean(memberId.value) &&
    cartCount.value > 0 &&
    Boolean(storeId.value) &&
    !stockProblem.value &&
    (!requiresPrescription.value || (!rxLoading.value && !rxBlockReason(rx.value, todayText(0, now.value)))) &&
    !submitting.value &&
    !confirming.value
)

/** 提交按钮被禁用时的原因，避免只灰掉不解释（R6） */
const submitHint = computed(() => {
  if (!memberId.value) return '当前账号未绑定会员档案'
  if (cartCount.value === 0) return '配镜清单为空，请先选镜'
  if (!storeId.value) return '请选择取镜门店'
  if (stockProblem.value) return stockProblem.value
  if (requiresPrescription.value) return rxBlockReason(rx.value, todayText(0, now.value))
  return ''
})

watch([requiresPrescription, usableRxList], ([required, records]) => {
  if (!required) rxId.value = null
  else if (!records.some(record => record.id === rxId.value)) rxId.value = records[0]?.id ?? null
})

async function loadStores() {
  storesLoading.value = true
  storesError.value = ''
  try {
    stores.value = (await api.publicStore.stores()) || []
    if (stores.value.length === 0) {
      storesError.value = '当前没有营业中的门店'
      return
    }
    storeId.value = resolveStoreId(stores.value, storeId.value)
    if (storeId.value) selectStore(storeId.value)
  } catch (e) {
    storesError.value = e.message
  } finally {
    storesLoading.value = false
  }
}

function onStoreChange(id) {
  selectStore(id)
}

async function loadPrescription() {
  rxError.value = ''
  rxLoading.value = true
  try {
    const list = (await api.optometry.byMember(memberId.value)) || []
    // 按验光日期倒序，默认选中最近一张「可用」处方
    rxList.value = list
      .slice()
      .sort((a, b) => String(b.examDate || '').localeCompare(String(a.examDate || '')))
  } catch (e) {
    rxList.value = []
    rxId.value = null
    rxError.value = e.message
  } finally {
    rxLoading.value = false
  }
}

async function loadMemberData() {
  const id = memberId.value
  if (!id) return
  memberLoading.value = true
  couponsLoading.value = true
  memberError.value = ''
  couponsError.value = ''
  const [memberResult, couponResult] = await Promise.allSettled([
    api.member.detail(id),
    api.coupon.my(id)
  ])
  if (memberResult.status === 'fulfilled') {
    member.value = memberResult.value
  } else {
    memberError.value = memberResult.reason?.message || '积分信息加载失败'
  }
  if (couponResult.status === 'fulfilled') {
    coupons.value = couponResult.value || []
  } else {
    couponsError.value = couponResult.reason?.message || '优惠券加载失败'
  }
  memberLoading.value = false
  couponsLoading.value = false
}

function esc(value) {
  return String(value ?? '').replace(/[&<>"']/g, (c) => {
    return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]
  })
}

function confirmHtml() {
  const rows = [
    ['取镜门店', currentStore.value?.name || `门店 ${storeId.value}`],
    ['镜片类型', requiresPrescription.value ? lensTypeLabel(lensType.value) : '仅购买镜架'],
    ['取镜方式', pickupTypeLabel(pickupType.value)],
    ['商品合计', money(goodsTotal.value)]
  ]
  if (couponDiscount.value > 0) rows.push(['优惠券抵扣', `-${money(couponDiscount.value)}`])
  if (pointsDiscount.value > 0) {
    rows.push(['积分抵扣', `-${money(pointsDiscount.value)}（使用 ${pointsToUse.value} 积分）`])
  }
  rows.push(['应付金额', money(payableAmount.value)])
  return rows
    .map(
      ([k, v]) =>
        `<div style="display:flex;justify-content:space-between;gap:24px;padding:3px 0;font-size:13px">` +
        `<span style="color:#8b93a1">${esc(k)}</span><strong>${esc(v)}</strong></div>`
    )
    .join('')
}

async function submit() {
  // 二次确认框渲染前允许连点，会开两个确认框并各自生成 requestId，最终重复下单
  if (confirming.value || submitting.value) return
  if (!memberId.value) {
    ElMessage.warning('当前账号未绑定会员档案，无法下单，请用顾客账号登录')
    return
  }
  if (!canSubmit.value) {
    ElMessage.warning(submitHint.value || '请核对订单内容')
    return
  }
  if (pointsToUse.value > 0 && pointsToUse.value % 100 !== 0) {
    ElMessage.warning('使用积分必须为 100 的整数倍')
    return
  }
  if (pointsToUse.value > maxUsablePoints.value) {
    ElMessage.warning(`本单最多可使用 ${maxUsablePoints.value} 积分`)
    return
  }

  const confirmed = confirmHtml()
  confirming.value = true
  try {
    await ElMessageBox.confirm(confirmed, '确认提交订单', {
      confirmButtonText: '提交订单',
      cancelButtonText: '再看看',
      dangerouslyUseHTMLString: true
    })
  } catch {
    confirming.value = false
    return
  }
  confirming.value = false

  now.value = Date.now()
  if (!canSubmit.value || confirmed !== confirmHtml()) return ElMessage.warning('订单内容发生变化，请重新核对')
  submitting.value = true
  try {
    const order = await api.order.create({
      storeId: storeId.value,
      memberId: memberId.value,
      prescriptionId: requiresPrescription.value ? rx.value.id : null,
      lensType: lensType.value,
      pickupType: pickupType.value,
      memberCouponId: selectedCouponId.value || null,
      pointsToUse: pointsToUse.value > 0 ? pointsToUse.value : null,
      items: cart.items.map((i) => ({ skuId: i.skuId, qty: i.qty }))
    })
    clearCart()
    ElMessage.success(`下单成功，订单号 ${order.orderNo}`)
    router.replace(`/orders/${order.orderNo}`)
  } catch (e) {
    ElMessage.error(e.message)
    await Promise.all([refreshStock(), ...(e.code === 409 && requiresPrescription.value ? [loadPrescription()] : [])])
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  await loadStores()
  await Promise.all([loadPrescription(), loadMemberData()])
})
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />
    <div class="wrap">
      <h1>确认订单</h1>

      <StateBlock v-if="cartCount === 0" title="清单是空的">
        <RouterLink to="/shop"><el-button size="small">去选镜</el-button></RouterLink>
      </StateBlock>

      <StateBlock
        v-else-if="!memberId"
        state="empty"
        title="当前账号未绑定会员档案"
        desc="员工账号不能使用顾客下单流程，请用顾客账号登录后下单"
      >
        <RouterLink to="/login"><el-button size="small">切换账号</el-button></RouterLink>
      </StateBlock>

      <template v-else>
        <section class="panel">
          <div class="panel-head"><h2>配镜清单</h2></div>
          <p v-if="stockProblem" class="hint" role="status">
            {{ stockProblem }}
            <el-button v-if="stockError" link type="primary" @click="refreshStock">重试</el-button>
          </p>
          <div v-for="item in cart.items" :key="item.skuId" class="row">
            <div class="info">
              <strong>{{ item.name }}</strong>
              <span class="meta">{{ item.spec }}</span>
            </div>
            <el-input-number
              v-model="item.qty"
              :min="1"
              :max="10"
              size="small"
              @change="updateQty(item.skuId, item.qty)"
            />
            <span class="price ml-num">{{ money(unitPrice(item) * item.qty) }}</span>
            <button class="rm" @click="removeItem(item.skuId)">移除</button>
          </div>
          <div class="total">
            合计 <span class="ml-num">{{ money(goodsTotal) }}</span>
          </div>
        </section>

        <section class="panel">
          <div class="panel-head"><h2>取镜门店</h2></div>
          <StateBlock v-if="storesLoading" state="loading" />
          <div v-else-if="storesError" class="hint err">
            {{ storesError }}
            <el-button size="small" text type="primary" @click="loadStores">重试</el-button>
          </div>
          <div v-else class="field">
            <el-select v-model="storeId" style="width: 300px" filterable @change="onStoreChange">
              <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="Number(s.id)" />
            </el-select>
            <span v-if="currentStore" class="meta">
              {{ currentStore.city }} · {{ currentStore.address }} · {{ currentStore.businessHours }}
            </span>
          </div>
        </section>

        <section class="panel">
          <div class="panel-head"><h2>镜片类型</h2></div>
          <div class="field">
            <el-radio-group v-model="lensType">
              <el-radio v-for="t in LENS_TYPES" :key="t.value" :value="t.value" border>
                {{ t.label }}
              </el-radio>
            </el-radio-group>
          </div>
          <p class="hint">
            库存片约 1~3 天可取；定制片约 5~7 天。
          </p>
        </section>

        <section class="panel">
          <div class="panel-head"><h2>取镜方式</h2></div>
          <div class="field">
            <el-radio-group v-model="pickupType">
              <el-radio v-for="t in PICKUP_TYPES" :key="t.value" :value="t.value" border>
                {{ t.label }}
              </el-radio>
            </el-radio-group>
          </div>
          <p class="hint">
            {{ pickupType === 'STORE' ? '到店出示取镜码，核对手机号后四位。' : '加工完成后由门店寄出。' }}
          </p>
        </section>

        <section class="panel">
          <div class="panel-head">
            <h2>优惠券</h2>
            <span v-if="member" class="meta">会员等级：{{ member.level || '—' }}</span>
          </div>
          <StateBlock v-if="couponsLoading" state="loading" />
          <div v-else-if="couponsError" class="hint err">{{ couponsError }}</div>
          <div v-else class="coupon-list">
            <label class="coupon" :class="{ on: selectedCouponId === null }">
              <input v-model="selectedCouponId" type="radio" :value="null" />
              <div class="coupon-main">
                <strong>不使用优惠券</strong>
              </div>
            </label>
            <label
              v-for="c in couponOptions"
              :key="c.id"
              class="coupon"
              :class="{ on: Number(selectedCouponId) === Number(c.id), disabled: !c.usable }"
            >
              <input
                v-model="selectedCouponId"
                type="radio"
                :value="Number(c.id)"
                :disabled="!c.usable"
              />
              <div class="coupon-main">
                <strong>
                  {{ c.name }}
                  <span class="coupon-type">{{ couponType(c.type) }}</span>
                </strong>
                <span class="meta">{{ c.benefit }}</span>
                <span v-if="!c.usable" class="reason">{{ c.reason }}</span>
                <span v-else-if="c.discount > 0" class="save">本单可减 {{ money(c.discount) }}</span>
              </div>
            </label>
            <p v-if="couponOptions.length === 0" class="hint">
              暂无优惠券
            </p>
          </div>
        </section>

        <section class="panel">
          <div class="panel-head">
            <h2>积分抵扣</h2>
            <span v-if="member" class="meta">当前积分：<span class="ml-num">{{ memberPoints }}</span></span>
          </div>
          <StateBlock v-if="memberLoading" state="loading" />
          <div v-else-if="memberError" class="hint err">{{ memberError }}</div>
          <div v-else class="field">
            <el-input-number
              v-model="pointsToUse"
              :min="0"
              :max="maxUsablePoints"
              :step="100"
              :disabled="maxUsablePoints === 0"
            />
            <span class="meta">
              最多可用 <span class="ml-num">{{ maxUsablePoints }}</span> 积分
            </span>
          </div>
          <p class="hint">
            100 积分抵 1 元，单笔最多抵订单金额的 20%。
          </p>
        </section>

        <section class="panel">
          <div class="panel-head"><h2>费用明细</h2></div>
          <div class="line"><span>商品合计</span><strong class="ml-num">{{ money(goodsTotal) }}</strong></div>
          <div v-if="couponDiscount > 0" class="line">
            <span>优惠券抵扣</span>
            <strong class="ml-num discount">-{{ money(couponDiscount) }}</strong>
          </div>
          <div v-if="pointsDiscount > 0" class="line">
            <span>积分抵扣（<span class="ml-num">{{ pointsToUse }}</span> 积分）</span>
            <strong class="ml-num discount">-{{ money(pointsDiscount) }}</strong>
          </div>
          <div class="line total">
            <span>应付</span><strong class="ml-num">{{ money(payableAmount) }}</strong>
          </div>
        </section>

        <section v-if="requiresPrescription" class="panel">
          <div class="panel-head"><h2>绑定处方</h2></div>
          <StateBlock v-if="rxLoading" state="loading" />
          <div v-else-if="rxList.length === 0" class="hint">
            {{ rxError || '还没有验光处方，配镜需要先完成验光' }}
            <RouterLink to="/booking">
              <el-button size="small" text type="primary">去预约验光</el-button>
            </RouterLink>
          </div>
          <div v-else class="rx-list">
            <label
              v-for="r in rxList"
              :key="r.id"
              class="rx-option"
              :class="{ on: Number(rxId) === Number(r.id), disabled: Boolean(rxBlockReason(r)) }"
            >
              <input
                v-model="rxId"
                type="radio"
                :value="r.id"
                :disabled="Boolean(rxBlockReason(r))"
              />
              <div class="rx-option-main">
                <div class="rx-line">
                  <span class="meta">处方号</span>
                  <strong class="ml-num">{{ r.recordNo }}</strong>
                </div>
                <div class="rx-line">
                  <span class="meta">验光日期</span>
                  <strong class="ml-num">{{ dateText(r.examDate) }}</strong>
                </div>
                <div class="rx-line">
                  <span class="meta">有效期至</span>
                  <strong class="ml-num">{{ dateText(r.validUntil) }}</strong>
                </div>
                <span v-if="r.fittingFlag" class="flag">{{ r.fittingFlag }}</span>
                <span v-if="rxBlockReason(r)" class="reason">{{ rxBlockReason(r) }}</span>
              </div>
            </label>
            <p v-if="usableRxList.length === 0" class="hint err">
              当前没有可用处方（复核中 / 已驳回 / 已过期），请重新验光后再下单。
            </p>
          </div>
        </section>

        <div class="submit">
          <el-button
            type="primary"
            size="large"
            :loading="submitting"
            :disabled="submitting || confirming || !canSubmit"
            :title="submitHint"
            @click="submit"
          >
            提交订单 · {{ money(payableAmount) }}
          </el-button>
          <p class="tip">
            审核通过后开始计时，请以订单支付截止时间为准。
          </p>
        </div>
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

h1 {
  margin: 0 0 var(--ml-gap-5);
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

/* 分区内联加载态：复用 StateBlock，压窄留白适配卡片 */
.panel :deep(.state) {
  padding: 28px var(--ml-gap-4);
}

.panel {
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  margin-bottom: var(--ml-gap-4);
  overflow: hidden;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-3);
  padding: var(--ml-gap-3) var(--ml-gap-4);
  border-bottom: 1px solid var(--ml-line);
}

.panel-head h2 {
  margin: 0;
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.row {
  display: grid;
  grid-template-columns: 1fr auto auto auto;
  align-items: center;
  gap: var(--ml-gap-3);
  padding: var(--ml-gap-3) var(--ml-gap-4);
  border-bottom: 1px solid var(--ml-line);
}

.info {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.info strong {
  font-weight: 500;
  font-size: var(--ml-fs-sm);
}

.meta {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.price {
  font-size: var(--ml-fs-sm);
}

.rm {
  border: none;
  background: none;
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
  cursor: pointer;
}

.rm:hover {
  color: var(--ml-danger);
}

.total {
  padding: var(--ml-gap-3) var(--ml-gap-4);
  text-align: right;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.total span {
  font-size: var(--ml-fs-lg);
  color: var(--ml-ink);
  font-weight: 500;
  margin-left: 6px;
}

.field {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--ml-gap-3);
  padding: var(--ml-gap-4);
}

.field :deep(.el-radio-group) {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.rx {
  padding: var(--ml-gap-4);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.rx-list {
  padding: var(--ml-gap-3) var(--ml-gap-4);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rx-option {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius);
  cursor: pointer;
}

.rx-option.on {
  border-color: var(--ml-brand);
  background: var(--ml-brand-soft);
}

.rx-option.disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.rx-option input {
  margin-top: 3px;
}

.rx-option-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.reason {
  color: var(--ml-danger);
  font-size: var(--ml-fs-xs);
}

.rx-line {
  display: flex;
  justify-content: space-between;
  font-size: var(--ml-fs-sm);
}

.flag {
  margin: 6px 0 0;
  padding: 8px 10px;
  border-radius: var(--ml-radius);
  background: var(--ml-warning-soft);
  color: var(--ml-warning);
  font-size: var(--ml-fs-sm);
}

.hint {
  margin: 0;
  padding: 0 var(--ml-gap-4) var(--ml-gap-3);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
  line-height: 1.6;
}

.hint.err {
  color: var(--ml-danger);
}

.coupon-list {
  padding: var(--ml-gap-3) var(--ml-gap-4);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.coupon {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius);
  cursor: pointer;
}

.coupon.on {
  border-color: var(--ml-brand);
  background: var(--ml-brand-soft);
}

.coupon.disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.coupon input {
  margin-top: 3px;
}

.coupon-main {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.coupon-main strong {
  font-size: var(--ml-fs-sm);
  font-weight: 500;
}

.coupon-type {
  margin-left: 6px;
  padding: 0 6px;
  border-radius: var(--ml-radius-pill);
  background: var(--ml-surface-2);
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
  font-weight: 400;
}

.reason {
  font-size: var(--ml-fs-xs);
  color: var(--ml-danger);
}

.save {
  font-size: var(--ml-fs-xs);
  color: var(--ml-brand);
}

.line {
  display: flex;
  justify-content: space-between;
  padding: 6px var(--ml-gap-4);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.line .discount {
  color: var(--ml-danger);
}

.line.total {
  border-top: 1px solid var(--ml-line);
  margin-top: 4px;
  padding-top: 10px;
  padding-bottom: var(--ml-gap-3);
}

.line.total strong {
  font-size: var(--ml-fs-lg);
  color: var(--ml-ink);
}

.submit {
  margin-top: var(--ml-gap-5);
  text-align: center;
}

.submit :deep(.el-button) {
  min-width: 240px;
}

.tip {
  margin: var(--ml-gap-3) 0 0;
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}
@media (max-width: 620px) {
  .wrap { padding: 14px; }
  .row { grid-template-columns: minmax(0, 1fr) auto; gap: 10px; }
  .rx-line { flex-wrap: wrap; gap: 4px; }
  .rx-option-main, .info { min-width: 0; overflow-wrap: anywhere; }
  .field :deep(.el-select) { max-width: 100%; }
}
</style>
