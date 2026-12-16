<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import AgentDrawer from '@/components/AgentDrawer.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { money, stockState } from '@ml/shared'
import { api, session } from '@/session'
import { addToCart, cartCount, cartTotal } from '@/cart'
import { resolveStoreId, selectStore, selectedStoreId } from '@/storePref'
import { distanceMeters, formatDistance, locate } from '@/utils/geo'

const products = ref([])
const loading = ref(false)
const failed = ref('')
const route = useRoute()
const category = ref('')
const keyword = ref('')
const openProduct = ref(null)
const brokenImages = ref(new Set())
watch(() => route.query.category, value => {
  category.value = ['FRAME', 'LENS'].includes(value) ? value : ''
}, { immediate: true })
const productPage = ref(1)
const PRODUCT_SIZE = 12
const productTotal = ref(0)
// 与顶栏共用当前门店，切换后自动重新拉本店库存
const storeId = selectedStoreId

const stores = ref([])
const storesLoading = ref(true)
const storesError = ref('')
const location = ref(null)
const locating = ref(false)

const agentVisible = ref(false)
const agentFrameId = ref()
const agentPreset = ref('')

const currentStore = computed(
  () => stores.value.find((s) => Number(s.id) === Number(storeId.value)) || null
)

/** 门店下拉项：有定位时带距离，方便顾客判断“最近”是哪家 */
const storeOptions = computed(() =>
  stores.value.map((s) => ({
    ...s,
    distanceText: storeDistanceText(s)
  }))
)

let productsSeq = 0

/** 门店切换后重新拉商品：库存三态是按门店算的，不刷新等于看错库存 */
async function loadProducts() {
  if (!storeId.value) return
  const seq = ++productsSeq
  loading.value = true
  failed.value = ''
  try {
    const data = await api.publicProduct.list({
      storeId: storeId.value,
      category: category.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: productPage.value,
      size: PRODUCT_SIZE
    })
    if (seq !== productsSeq) return
    products.value = Array.isArray(data) ? data : data?.list || []
    productTotal.value = Number(data?.total || products.value.length)
  } catch (e) {
    if (seq !== productsSeq) return
    failed.value = e.message
    products.value = []
    productTotal.value = 0
  } finally {
    if (seq === productsSeq) loading.value = false
  }
}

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
    stores.value = []
  } finally {
    storesLoading.value = false
  }
}

function onStoreChange(id) {
  selectStore(id)
}

function distanceTextOf(s) {
  if (!location.value) return ''
  const text = storeDistanceText(s)
  return text ? ` · 距你 ${text}` : ''
}

function storeDistanceText(s) {
  if (!location.value) return ''
  if (!s.longitude || !s.latitude) return ''
  const lng = Number(s.longitude)
  const lat = Number(s.latitude)
  if (!Number.isFinite(lng) || !Number.isFinite(lat)) return ''
  return formatDistance(distanceMeters(location.value.lng, location.value.lat, lng, lat))
}

/** 用户主动点“选最近门店”才请求定位，避免游客一进页面就被弹权限框 */
async function pickNearest() {
  if (locating.value) return
  if (storesLoading.value) {
    ElMessage.info('门店正在加载，请稍候')
    return
  }
  if (!stores.value.length) {
    ElMessage.warning('暂无可选门店，请稍后重试')
    return
  }
  locating.value = true
  const result = await locate()
  locating.value = false
  if (!result.ok) {
    ElMessage.warning(result.message)
    return
  }
  location.value = { lng: result.lng, lat: result.lat }
  const ranked = stores.value
    .map((s) => {
      const text = storeDistanceText(s)
      if (!text) return null
      const lng = Number(s.longitude)
      const lat = Number(s.latitude)
      return { id: Number(s.id), meters: distanceMeters(result.lng, result.lat, lng, lat), text }
    })
    .filter(Boolean)
    .sort((a, b) => a.meters - b.meters)

  if (ranked.length === 0) {
    ElMessage.warning('门店暂未配置坐标，请手动选择门店')
    return
  }
  const nearest = ranked[0]
  if (Number(storeId.value) !== nearest.id) {
    selectStore(nearest.id)
  }
  ElMessage.success(`已选最近门店，距离 ${nearest.text}`)
}

/** 带着商品上下文问顾问，用户不用描述自己在看哪一副 */
function askAgent(product) {
  // /agent/chat 需要登录身份（游客态必 401），这里先提示登录，避免打开抽屉后必然报错
  if (!session.authed) {
    ElMessage.warning('登录后可使用配镜顾问')
    return
  }
  agentFrameId.value = product.category === 'FRAME' ? product.spuId : undefined
  agentPreset.value = agentFrameId.value
    ? `这副镜架（${product.name}）适合什么样的人？它的材质和框型有什么特点？`
    : `请介绍这款镜片（${product.name}）涉及的镜片知识，未录入的参数请勿猜测。`
  agentVisible.value = true
}

function pick(product, sku) {
  addToCart({
    skuId: sku.skuId,
    name: product.name,
    spec: sku.spec || sku.refractiveIndex || '标准',
    price: sku.price,
    storeId: storeId.value
  })
}

function search() {
  productPage.value = 1
  return loadProducts()
}

watch(storeId, () => { openProduct.value = null })

// 门店切换、分类切换都要重新拉商品：库存三态是按门店算的，不刷新等于看错库存。
// immediate 是必须的：从别的页面回来时门店选择被记住了，storeId 不会"变化"，
// 只靠 watch 会一次都不触发，页面就停在"暂无可售商品"。
watch(
  [storeId, category],
  () => {
    productPage.value = 1
    if (storeId.value) loadProducts()
  },
  { immediate: true }
)

onMounted(loadStores)
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />

    <div class="wrap">
      <div class="head">
        <div>
          <h1>挑选镜架</h1>
        </div>
        <div class="filters">
          <button :class="{ on: category === '' }" @click="category = ''">全部</button>
          <button :class="{ on: category === 'FRAME' }" @click="category = 'FRAME'">镜架</button>
          <button :class="{ on: category === 'LENS' }" @click="category = 'LENS'">镜片</button>
        </div>
      </div>

      <el-input v-model="keyword" class="product-search" clearable aria-label="商品搜索"
        placeholder="搜索商品名称" @keyup.enter="search" @clear="search">
        <template #append><el-button @click="search">搜索</el-button></template>
      </el-input>

      <section class="storebar">
        <div class="store-pick">
          <span class="label">取镜门店</span>
          <el-select
            v-model="storeId"
            :loading="storesLoading"
            placeholder="选择门店"
            style="width: 300px"
            filterable
            popper-class="store-select-popper"
            @change="onStoreChange"
          >
            <el-option
              v-for="s in storeOptions"
              :key="s.id"
              :label="s.name"
              :value="Number(s.id)"
            >
              <div class="opt">
                <span class="opt-name">{{ s.name }}</span>
                <span class="opt-meta">{{ s.city }} · {{ s.address }}{{ distanceTextOf(s) }}</span>
              </div>
            </el-option>
          </el-select>
          <el-button :loading="locating" @click="pickNearest">选最近门店</el-button>
        </div>
        <div v-if="currentStore" class="store-detail">
          <strong>{{ currentStore.name }}</strong>
          <span class="meta">
            {{ currentStore.city }} · {{ currentStore.address }} · {{ currentStore.businessHours }}
            · <a class="ml-num" :href="`tel:${currentStore.phone}`">{{ currentStore.phone }}</a>
          </span>
        </div>
      </section>

      <StateBlock v-if="storesLoading || loading" state="loading" />
      <StateBlock v-else-if="storesError" state="error" :desc="storesError">
        <el-button size="small" @click="loadStores">重试</el-button>
      </StateBlock>
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="loadProducts">重试</el-button>
      </StateBlock>
      <StateBlock v-else-if="products.length === 0" title="暂无可售商品" />

      <div v-else class="grid">
        <article v-for="p in products" :key="p.spuId" class="card">
          <div class="thumb">
            <img v-if="p.image && !brokenImages.has(p.image)" loading="lazy" decoding="async" :src="p.image" :alt="p.name"
              @error="brokenImages.add(p.image)" />
            <span v-else class="ph">{{ p.category === 'LENS' ? '镜片' : '镜架' }}</span>
          </div>
          <div class="body">
            <div class="title-row">
              <h3><button class="product-name" type="button" @click="openProduct = p">{{ p.name }}</button></h3>
              <button class="ask" @click="askAgent(p)">问顾问</button>
            </div>
            <p class="meta">{{ p.brand || '—' }}<template v-if="p.material"> · {{ p.material }}</template></p>
            <p v-if="p.frameShape" class="meta">
              {{ p.frameShape }}<template v-if="p.faceFit"> · 适合{{ p.faceFit }}</template>
            </p>
            <p v-if="p.weightG" class="meta">整架约 <span class="ml-num">{{ p.weightG }}</span>g</p>

            <div class="skus">
              <div v-for="s in p.skus" :key="s.skuId" class="sku">
                <span class="spec">{{ s.spec || s.refractiveIndex || '标准' }}</span>
                <span class="price ml-num">{{ money(s.price) }}</span>
                <span class="stock" :class="stockState(s.stockState).tone">
                  {{ stockState(s.stockState).label }}
                </span>
                <el-button
                  size="small"
                  plain
                  :disabled="s.stockState === 'OUT'"
                  @click="pick(p, s)"
                >
                  加入清单
                </el-button>
              </div>
            </div>
          </div>
        </article>
      </div>

      <div v-if="productTotal > PRODUCT_SIZE" class="pager">
        <el-pagination
          v-model:current-page="productPage"
          :page-size="PRODUCT_SIZE"
          :total="productTotal"
          layout="prev, pager, next"
          size="small"
          @current-change="loadProducts"
        />
      </div>

      <div v-if="cartCount > 0" class="cartbar">
        <div class="sum">
          <strong class="ml-num">{{ cartCount }}</strong> 件 · <span class="ml-num">{{ money(cartTotal) }}</span>
        </div>
        <RouterLink to="/checkout" class="go">去结算</RouterLink>
      </div>
    </div>

    <el-drawer :model-value="!!openProduct" :title="openProduct?.name || '商品详情'" size="min(480px, 100vw)"
      @update:model-value="value => { if (!value) openProduct = null }">
      <template v-if="openProduct">
        <img v-if="openProduct.image && !brokenImages.has(openProduct.image)" class="detail-image" :src="openProduct.image"
          :alt="openProduct.name" @error="brokenImages.add(openProduct.image)" />
        <dl class="details">
          <div v-for="field in [{ label: '品牌', key: 'brand' }, { label: '材质', key: 'material' },
            { label: '框形', key: 'frameShape' }, { label: '适配', key: 'faceFit' },
            { label: '镜框宽', key: 'frameWidthA', unit: ' mm' }, { label: '鼻梁宽', key: 'frameBridgeDbl', unit: ' mm' },
            { label: '镜框高', key: 'frameHeightB', unit: ' mm' }, { label: '重量', key: 'weightG', unit: ' g' }]" :key="field.key">
            <template v-if="openProduct[field.key]"><dt>{{ field.label }}</dt>
              <dd>{{ openProduct[field.key] }}{{ field.unit }}</dd></template>
          </div>
        </dl>
        <div v-for="sku in openProduct.skus" :key="sku.skuId" class="detail-sku">
          <span>{{ sku.spec || '标准' }}<small v-if="sku.refractiveIndex"> · 折射率 {{ sku.refractiveIndex }}</small></span>
          <span>{{ money(sku.price) }} · {{ stockState(sku.stockState).label }}</span>
          <el-button size="small" :disabled="sku.stockState === 'OUT'" @click="pick(openProduct, sku)">加入清单</el-button>
        </div>
      </template>
    </el-drawer>
    <AgentDrawer v-model="agentVisible" :preset="agentPreset" :spu-id="agentFrameId" :store-id="storeId" title="配镜顾问" />
  </div>
</template>

<style scoped>
.product-search { max-width: 320px; margin-bottom: 12px; }
.product-name { border: 0; padding: 0; background: none; font: inherit; color: inherit; text-align: left; cursor: pointer; }
.product-name:hover { color: var(--ml-brand); }
.detail-image { width: 100%; max-height: 240px; object-fit: contain; }
.details div:not(:empty), .detail-sku { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 8px 0; border-bottom: 1px solid var(--ml-line); }
.details dd { margin: 0 0 0 auto; }
.detail-sku .el-button { margin-left: auto; }
.wrap {
  max-width: 1120px;
  margin: 0 auto;
  padding: var(--ml-gap-5);
}

.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
}

.head h1 {
  margin: 0;
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.filters {
  display: flex;
  gap: 4px;
  background: var(--ml-surface-2);
  padding: 4px;
  border-radius: var(--ml-radius-pill);
}

.filters button {
  border: none;
  background: transparent;
  padding: 6px 16px;
  border-radius: var(--ml-radius-pill);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
  cursor: pointer;
  transition: background-color var(--ml-fast) var(--ml-ease),
    color var(--ml-fast) var(--ml-ease),
    box-shadow var(--ml-fast) var(--ml-ease);
}

.filters button.on {
  background: var(--ml-surface);
  color: var(--ml-ink);
  font-weight: 500;
  box-shadow: var(--ml-shadow-1);
}

.storebar {
  padding: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
}

.store-pick {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--ml-gap-3);
}

.label {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
  white-space: nowrap;
}

/* 窄屏：门店下拉占满一行，“选最近门店”按钮换到下一行，别把标签挤成竖排 */
@media (max-width: 680px) {
  .store-pick :deep(.el-select) {
    width: 100% !important;
  }

  .store-pick :deep(.el-button) {
    width: 100%;
  }
}

.store-detail {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: var(--ml-gap-3);
}

.store-detail strong {
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.store-detail .meta {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.store-detail a {
  color: var(--ml-brand);
  text-decoration: none;
}

/* 下拉选项是两行（门店名 / 城市·地址），行高交给这里控制，
   选项本身的高度在 styles/app.css 里按两行放开 */
.opt {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  line-height: 1.4;
}

.opt-name {
  font-size: var(--ml-fs-base);
  color: var(--ml-ink);
}

.opt-meta {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

/* 地址可能很长：单行省略，别把下拉撑宽或折成第三行 */
.opt-name,
.opt-meta {
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--ml-gap-4);
}

/* 手机/窄窗口下 3 列会把卡片压到 90px 宽，标题和 SKU 行全挤在一起，
   所以按宽度降列数：≤1024px 两列，≤680px 一列。 */
@media (max-width: 1024px) {
  .grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 680px) {
  .grid {
    grid-template-columns: minmax(0, 1fr);
    gap: var(--ml-gap-3);
  }

  .body {
    padding: var(--ml-gap-3);
  }
}

.card {
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.thumb {
  aspect-ratio: 4 / 3;
  background: #fff;
  display: grid;
  place-items: center;
  overflow: hidden;
}

.thumb img {
  width: 100%;
  height: 100%;
  padding: 14px;
  object-fit: contain;
}

.ph {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.body {
  padding: var(--ml-gap-4);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

h3 {
  margin: 0;
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.title-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.ask {
  border: none;
  background: none;
  padding: 0;
  font-size: var(--ml-fs-xs);
  color: var(--ml-brand);
  cursor: pointer;
  white-space: nowrap;
}

.ask:hover {
  text-decoration: underline;
}

.meta {
  margin: 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.skus {
  margin-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

/* SKU 行：卡片窄的时候 4 个元素挤不进一行会把「库存紧张」折成两行并压到价格上，
   所以改成可换行的 flex，并对每段单独做 nowrap / 省略，宽度再窄也不重叠。 */
.sku {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 8px;
  padding: 8px 0;
  border-top: 1px dashed var(--ml-line);
  font-size: var(--ml-fs-sm);
}

.sku:first-child {
  border-top: 0;
  padding-top: 2px;
}

.spec {
  flex: 1 1 72px;
  min-width: 0;
  color: var(--ml-ink-2);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.price {
  flex: none;
  font-weight: 500;
  white-space: nowrap;
}

.stock {
  flex: none;
  font-size: var(--ml-fs-xs);
  padding: 2px 8px;
  border-radius: var(--ml-radius-pill);
  white-space: nowrap;
}

.sku :deep(.el-button) {
  flex: none;
  margin-left: auto;
}

.stock.success {
  background: var(--ml-success-soft);
  color: var(--ml-success);
}

.stock.warning {
  background: var(--ml-warning-soft);
  color: var(--ml-warning);
}

.stock.danger {
  background: var(--ml-danger-soft);
  color: var(--ml-danger);
}

.stock.muted {
  background: var(--ml-surface-2);
  color: var(--ml-ink-3);
}

.cartbar {
  position: sticky;
  bottom: var(--ml-gap-4);
  margin-top: var(--ml-gap-5);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  padding: 12px 16px;
  background: var(--ml-surface);
  border: 1px solid var(--ml-brand-line);
  border-radius: var(--ml-radius-pill);
  box-shadow: var(--ml-shadow-2);
}

.sum {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
}

.sum strong {
  color: var(--ml-ink);
  font-weight: 500;
}

.go {
  padding: 8px 22px;
  border-radius: var(--ml-radius-pill);
  background: var(--ml-brand);
  color: #fff;
  text-decoration: none;
  font-size: var(--ml-fs-sm);
  transition: background-color var(--ml-fast) var(--ml-ease),
    transform var(--ml-fast) var(--ml-ease);
}

.go:hover {
  background: var(--ml-brand-hover);
}

.go:active {
  transform: scale(0.98);
}
.pager {
  display: flex;
  justify-content: center;
  padding: var(--ml-gap-4) 0;
}
</style>
