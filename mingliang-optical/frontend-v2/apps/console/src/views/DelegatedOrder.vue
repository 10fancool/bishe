<script setup>
import { rxBlockReason } from '@ml/shared'
/**
 * 门店代客下单：会员到店后由店员/店长代为创建配镜订单。
 *
 * 后端 OrderService.create 对员工账号强制校验：
 * - 只能为当前门店下单（总部/管理员除外）；
 * - 必须填写 delegationReason 委托依据；
 * - 绑定处方必须属于该会员且未被驳回。
 * 提交后订单进入「待审核」，由独立审核岗处理，避免店员自审。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { useOrderStock } from '@ml/ui/useOrderStock.js'
import { useUnsavedChanges } from '@ml/ui/useUnsavedChanges.js'
import ConsoleShell from '@/components/ConsoleShell.vue'
import { LENS_TYPES, PICKUP_TYPES, dateText, money, stockState } from '@ml/shared'
import { api, hasAnyRole, session } from '@/session'
import { elTagType } from '@/utils'

const router = useRouter()

const canOperate = computed(() => hasAnyRole(['SALES', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']))
const isHQ = computed(() => hasAnyRole(['HQ_OPS', 'SYS_ADMIN']))

const stores = ref([])
const storeId = ref(session.user?.storeId || null)
const storeLoading = ref(false)

const memberOptions = ref([])
const memberLoading = ref(false)
const selectedMemberId = ref(null)
const member = ref(null)

const productKeyword = ref('')
const products = ref([])
const productLoading = ref(false)
const productFailed = ref('')
const selectedSpuId = ref(null)
const selectedSkuId = ref(null)
const addingQty = ref(1)

const items = ref([])

const rxList = ref([])
const rxId = ref(null)
const rxLoading = ref(false)
const rxError = ref('')

const lensType = ref('STOCK')
const { catalog, requiresPrescription, problem: stockProblem, error: stockError, refresh: refreshStock } =
  useOrderStock(api, storeId, () => items.value, lensType)
const pickupType = ref('STORE')
const delegationReason = ref('')
const remark = ref('')
const submitting = ref(false)
const { markSaved } = useUnsavedChanges(
  () => [member.value?.id, items.value, delegationReason.value, remark.value],
  () => ElMessageBox.confirm('订单尚未提交，确认离开吗？', '未提交的订单', { type: 'warning' })
)

const currentStore = computed(
  () => stores.value.find((store) => Number(store.id) === Number(storeId.value)) || null
)
const storeLabel = computed(() => currentStore.value?.name || (storeId.value ? `门店 ${storeId.value}` : '请选择门店'))

const selectedSpu = computed(
  () => products.value.find((product) => Number(product.spuId) === Number(selectedSpuId.value)) || null
)
const skuOptions = computed(() => selectedSpu.value?.skus || [])
const selectedSku = computed(
  () => skuOptions.value.find((sku) => Number(sku.skuId) === Number(selectedSkuId.value)) || null
)

const itemsTotal = computed(() =>
  items.value.reduce((sum, item) => sum + itemPrice(item) * item.qty, 0)
)
const itemPrice = (item) => Number(catalog.value.get(Number(item.skuId))?.price ?? item.price ?? 0)

const usableRxList = computed(() => rxList.value.filter((record) => !rxBlockReason(record)))
const selectedRx = computed(
  () => rxList.value.find((record) => Number(record.id) === Number(rxId.value)) || null
)

const canSubmit = computed(
  () =>
    canOperate.value &&
    Boolean(member.value?.id) &&
    Boolean(storeId.value) &&
    items.value.length > 0 &&
    !stockProblem.value &&
    (!requiresPrescription.value || (!rxLoading.value && !rxBlockReason(selectedRx.value))) &&
    delegationReason.value.trim().length > 0 &&
    !submitting.value
)

const submitHint = computed(() => {
  if (!canOperate.value) return '当前岗位无代客下单权限'
  if (!member.value?.id) return '请先选择到店会员'
  if (!storeId.value) return '请选择门店'
  if (items.value.length === 0) return '请至少加入一件商品'
  if (stockProblem.value) return stockProblem.value
  if (requiresPrescription.value && rxBlockReason(selectedRx.value)) return rxBlockReason(selectedRx.value)
  if (!delegationReason.value.trim()) return '请填写委托依据'
  return ''
})

watch([requiresPrescription, usableRxList], ([required, records]) => {
  if (!required) rxId.value = null
  else if (!records.some(record => record.id === rxId.value)) rxId.value = records[0]?.id ?? null
})

async function loadStores() {
  storeLoading.value = true
  try {
    stores.value = (await api.publicStore.stores()) || []
    if (!storeId.value && stores.value.length) {
      storeId.value = Number(stores.value[0].id)
    }
  } catch {
    stores.value = []
  } finally {
    storeLoading.value = false
  }
}

async function searchMembers(query) {
  const keyword = String(query || '').trim()
  if (!keyword) {
    memberOptions.value = []
    return
  }
  memberLoading.value = true
  try {
    memberOptions.value = (await api.member.list(keyword)) || []
  } catch {
    memberOptions.value = []
  } finally {
    memberLoading.value = false
  }
}

function onMemberChange(value) {
  selectedMemberId.value = value
  member.value = memberOptions.value.find((item) => Number(item.id) === Number(value)) || null
  rxList.value = []
  rxId.value = null
  rxError.value = ''
  if (value) loadPrescriptions(value)
}

async function loadPrescriptions(memberId) {
  rxLoading.value = true
  rxError.value = ''
  try {
    const list = (await api.optometry.byMember(memberId)) || []
    if (memberId !== selectedMemberId.value) return
    rxList.value = list
      .slice()
      .sort((a, b) => String(b.examDate || '').localeCompare(String(a.examDate || '')))
  } catch (error) {
    if (memberId !== selectedMemberId.value) return
    rxList.value = []
    rxId.value = null
    rxError.value = error?.message || '处方加载失败'
  } finally {
    if (memberId === selectedMemberId.value) rxLoading.value = false
  }
}

async function loadProducts() {
  productLoading.value = true
  productFailed.value = ''
  try {
    products.value =
      (await api.publicProduct.list({
        storeId: storeId.value || undefined,
        keyword: productKeyword.value.trim() || undefined
      })) || []
  } catch (error) {
    products.value = []
    productFailed.value = error?.message || '商品加载失败'
  } finally {
    productLoading.value = false
  }
}

function onStoreChange() {
  selectedSpuId.value = null
  selectedSkuId.value = null
  loadProducts()
}

function onSpuChange() {
  selectedSkuId.value = skuOptions.value[0]?.skuId ?? null
}

function addItem() {
  if (!selectedSpu.value || !selectedSku.value) {
    ElMessage.warning('请先选择商品与规格')
    return
  }
  const qty = Math.max(1, Number(addingQty.value) || 1)
  const existing = items.value.find((item) => Number(item.skuId) === Number(selectedSku.value.skuId))
  if (existing) {
    existing.qty = Math.min(10, existing.qty + qty)
  } else {
    items.value.push({
      skuId: selectedSku.value.skuId,
      name: selectedSpu.value.name,
      spec: selectedSku.value.spec || selectedSku.value.refractiveIndex || '',
      price: Number(selectedSku.value.price || 0),
      qty: Math.min(10, qty)
    })
  }
  addingQty.value = 1
}

function removeItem(skuId) {
  items.value = items.value.filter((item) => Number(item.skuId) !== Number(skuId))
}

async function submit() {
  if (!canSubmit.value) {
    ElMessage.warning(submitHint.value)
    return
  }
  submitting.value = true
  try {
    const order = await api.order.create({
      storeId: storeId.value,
      memberId: member.value.id,
      prescriptionId: requiresPrescription.value ? rxId.value : null,
      lensType: lensType.value,
      pickupType: pickupType.value,
      delegationReason: delegationReason.value.trim(),
      remark: remark.value.trim() || null,
      items: items.value.map((item) => ({ skuId: item.skuId, qty: item.qty }))
    })
    ElMessage.success(`代客下单成功，订单号 ${order?.orderNo || ''}`)
    markSaved()
    router.push('/orders')
  } catch (error) {
    ElMessage.error(error?.message || '下单失败')
    await Promise.all([refreshStock(), ...(error.code === 409 && requiresPrescription.value && member.value
      ? [loadPrescriptions(member.value.id)] : [])])
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  await loadStores()
  await loadProducts()
})
</script>

<template>
  <ConsoleShell title="代客下单">
    <template #actions>
      <el-button :loading="productLoading" @click="loadProducts">刷新商品</el-button>
    </template>

    <p class="tip">
      为到店会员创建配镜订单。提交后订单进入「待审核」，由独立审核岗确认后才能支付；委托依据会写入订单与审计。
    </p>

    <StateBlock v-if="!canOperate" state="empty" title="当前岗位无代客下单权限" desc="代客下单由店员、店长、总部运营或系统管理员操作" />

    <div v-else class="ml-page">
      <section class="panel">
        <div class="panel-head"><h2>会员与门店</h2></div>
        <div class="form-grid">
          <div class="field">
            <label>门店</label>
            <el-select
              v-if="isHQ"
              v-model="storeId"
              :loading="storeLoading"
              filterable
              placeholder="选择门店"
              style="width: 280px"
              @change="onStoreChange"
            >
              <el-option v-for="store in stores" :key="store.id" :label="store.name" :value="Number(store.id)" />
            </el-select>
            <span v-else class="store-text">{{ storeLabel }}</span>
          </div>
          <div class="field">
            <label>会员</label>
            <el-select
              v-model="selectedMemberId"
              filterable
              remote
              clearable
              :remote-method="searchMembers"
              :loading="memberLoading"
              placeholder="输入姓名或手机号搜索会员"
              style="width: 280px"
              @change="onMemberChange"
            >
              <el-option
                v-for="item in memberOptions"
                :key="item.id"
                :label="`${item.name} · ${item.phone || ''}`"
                :value="item.id"
              />
            </el-select>
            <span v-if="member" class="meta">
              {{ member.name }} · {{ member.level || '普通会员' }} · 积分
              <span class="ml-num">{{ member.points ?? 0 }}</span>
            </span>
          </div>
        </div>
      </section>

      <section class="panel">
        <div class="panel-head">
          <h2>选择商品</h2>
          <div class="head-actions">
            <el-input
              v-model="productKeyword"
              placeholder="搜索商品名称"
              clearable
              style="width: 200px"
              @keyup.enter="loadProducts"
            />
            <el-button :loading="productLoading" @click="loadProducts">搜索</el-button>
          </div>
        </div>

        <StateBlock v-if="productLoading" state="loading" />
        <StateBlock v-else-if="productFailed" state="error" :desc="productFailed">
          <el-button size="small" @click="loadProducts">重试</el-button>
        </StateBlock>
        <StateBlock v-else-if="products.length === 0" title="没有可选商品" desc="当前门店暂无可售商品，或调整搜索关键词" />
        <template v-else>
          <div class="form-grid picker">
            <div class="field">
              <label>商品</label>
              <el-select v-model="selectedSpuId" filterable placeholder="选择商品" style="width: 300px" @change="onSpuChange">
                <el-option
                  v-for="product in products"
                  :key="product.spuId"
                  :label="`${product.name}${product.brand ? ' · ' + product.brand : ''}`"
                  :value="product.spuId"
                />
              </el-select>
            </div>
            <div class="field">
              <label>规格</label>
              <el-select v-model="selectedSkuId" placeholder="选择规格" style="width: 300px" :disabled="!selectedSpuId">
                <el-option
                  v-for="sku in skuOptions"
                  :key="sku.skuId"
                  :label="`${sku.spec || sku.refractiveIndex || '默认'} · ${money(sku.price)} · ${stockState(sku.stockState).label}`"
                  :value="sku.skuId"
                />
              </el-select>
            </div>
            <div class="field">
              <label>数量</label>
              <el-input-number v-model="addingQty" :min="1" :max="10" />
              <el-button type="primary" plain @click="addItem">加入清单</el-button>
            </div>
          </div>

          <div v-if="selectedSku" class="sku-note">
            单价 <strong class="ml-num">{{ money(selectedSku.price) }}</strong>
            <el-tag size="small" :type="elTagType(stockState(selectedSku.stockState).tone)">
              {{ stockState(selectedSku.stockState).label }}
            </el-tag>
          </div>

          <el-table v-if="items.length" :data="items" size="small" class="items-table">
            <el-table-column prop="name" label="商品" min-width="160" />
            <el-table-column prop="spec" label="规格" min-width="130" />
            <el-table-column label="单价" width="100" align="right">
              <template #default="{ row }"><span class="ml-num">{{ money(itemPrice(row)) }}</span></template>
            </el-table-column>
            <el-table-column label="数量" width="120" align="center">
              <template #default="{ row }">
                <el-input-number v-model="row.qty" :min="1" :max="10" size="small" />
              </template>
            </el-table-column>
            <el-table-column label="小计" width="110" align="right">
              <template #default="{ row }"><span class="ml-num">{{ money(itemPrice(row) * row.qty) }}</span></template>
            </el-table-column>
            <el-table-column label="操作" width="70">
              <template #default="{ row }">
                <el-button link type="danger" size="small" @click="removeItem(row.skuId)">移除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <p v-if="stockProblem" role="status">
            {{ stockProblem }}
            <el-button v-if="stockError" link type="primary" @click="refreshStock">重试</el-button>
          </p>
          <div v-if="items.length" class="items-total">
            合计 <span class="ml-num">{{ money(itemsTotal) }}</span>
          </div>
        </template>
      </section>

      <section v-if="requiresPrescription" class="panel">
        <div class="panel-head"><h2>绑定处方</h2></div>
        <StateBlock v-if="!member" state="empty" title="请先选择会员" desc="处方按会员档案加载" />
        <StateBlock v-else-if="rxLoading" state="loading" />
        <StateBlock v-else-if="rxError" state="error" :desc="rxError">
          <el-button size="small" @click="loadPrescriptions(member.id)">重试</el-button>
        </StateBlock>
        <StateBlock v-else-if="rxList.length === 0" title="该会员还没有验光处方" desc="请先在验光工作台完成验光建档" />
        <div v-else class="rx-list">
          <label
            v-for="record in rxList"
            :key="record.id"
            class="rx-option"
            :class="{ on: Number(rxId) === Number(record.id), disabled: Boolean(rxBlockReason(record)) }"
          >
            <input v-model="rxId" type="radio" :value="record.id" :disabled="Boolean(rxBlockReason(record))" />
            <div class="rx-main">
              <div class="rx-line">
                <span class="meta">处方号</span>
                <strong class="ml-num">{{ record.recordNo }}</strong>
              </div>
              <div class="rx-line">
                <span class="meta">验光日期</span>
                <strong class="ml-num">{{ dateText(record.examDate) }}</strong>
              </div>
              <div class="rx-line">
                <span class="meta">有效期至</span>
                <strong class="ml-num">{{ dateText(record.validUntil) }}</strong>
              </div>
              <span v-if="rxBlockReason(record)" class="reason">{{ rxBlockReason(record) }}</span>
            </div>
          </label>
          <p v-if="usableRxList.length === 0" class="hint err">
            当前没有可用处方（复核中 / 已驳回 / 已过期），请重新验光后再下单。
          </p>
        </div>
      </section>

      <section class="panel">
        <div class="panel-head"><h2>订单设置</h2></div>
        <div class="form-grid">
          <div class="field">
            <label>镜片类型</label>
            <el-radio-group v-model="lensType">
              <el-radio v-for="type in LENS_TYPES" :key="type.value" :value="type.value" border>{{ type.label }}</el-radio>
            </el-radio-group>
          </div>
          <div class="field">
            <label>取镜方式</label>
            <el-radio-group v-model="pickupType">
              <el-radio v-for="type in PICKUP_TYPES" :key="type.value" :value="type.value" border>{{ type.label }}</el-radio>
            </el-radio-group>
          </div>
          <div class="field full">
            <label>委托依据 <em>*</em></label>
            <el-input
              v-model="delegationReason"
              type="textarea"
              :rows="2"
              maxlength="200"
              show-word-limit
              placeholder="例如：会员张明到店配镜，店员王芳代为下单"
            />
          </div>
          <div class="field full">
            <label>订单备注</label>
            <el-input
              v-model="remark"
              type="textarea"
              :rows="2"
              maxlength="200"
              show-word-limit
              placeholder="选填，例如：顾客要求加急加工"
            />
          </div>
        </div>
      </section>

      <div class="submit-bar">
        <div class="total">
          合计 <strong class="ml-num">{{ money(itemsTotal) }}</strong>
        </div>
        <el-button
          type="primary"
          size="large"
          :loading="submitting"
          :disabled="!canSubmit"
          :title="submitHint"
          @click="submit"
        >
          提交代客订单
        </el-button>
      </div>
      <p class="hint">{{ submitHint || '审核通过后开始计时，请以订单支付截止时间为准。' }}</p>
    </div>
  </ConsoleShell>
</template>

<style scoped>
.tip {
  margin: 0 0 var(--ml-gap-3);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
  line-height: 1.6;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--ml-gap-3) var(--ml-gap-4);
  padding: var(--ml-gap-4);
}

.form-grid.picker {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.field.full {
  grid-column: 1 / -1;
}

.field label {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.field label em {
  color: var(--ml-danger);
  font-style: normal;
}

.field .el-radio-group {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.store-text {
  padding: 6px 0;
  font-size: var(--ml-fs-sm);
}

.meta {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sku-note {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 var(--ml-gap-4) var(--ml-gap-3);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.items-table {
  margin-top: var(--ml-gap-2);
}

.items-total {
  padding: var(--ml-gap-3) var(--ml-gap-4);
  text-align: right;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.items-total span {
  margin-left: 6px;
  font-size: var(--ml-fs-lg);
  color: var(--ml-ink);
}

.rx-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: var(--ml-gap-3) var(--ml-gap-4);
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

.rx-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.rx-line {
  display: flex;
  justify-content: space-between;
  font-size: var(--ml-fs-sm);
}

.reason {
  color: var(--ml-danger);
  font-size: var(--ml-fs-xs);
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

.submit-bar {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--ml-gap-4);
  padding: var(--ml-gap-4);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  background: var(--ml-surface);
}

.total {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.total strong {
  margin-left: 6px;
  font-size: var(--ml-fs-xl);
  color: var(--ml-brand);
}

@media (max-width: 900px) {
  .form-grid,
  .form-grid.picker {
    grid-template-columns: 1fr;
  }
}
</style>
