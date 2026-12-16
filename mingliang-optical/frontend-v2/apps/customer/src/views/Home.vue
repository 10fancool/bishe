<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import AgentDrawer from '@/components/AgentDrawer.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { api, isCustomer } from '@/session'
import { todayText, pastCalendarDay, slotStarted } from '@ml/shared'
import { useClock } from '@ml/ui'
import { selectStore, selectedStoreId, resolveStoreId } from '@/storePref'
const router = useRouter()
const stores = ref([])
const availability = ref([])
const loading = ref(true)
const failed = ref('')
const storeId = selectedStoreId
const date = ref(todayText(1))
const agentVisible = ref(false)
const selectedStore = computed(() => stores.value.find((s) => s.id === storeId.value))
const now = useClock(10000)
const slots = computed(() => {
  const row = availability.value.find(a => Number(a.storeId) === storeId.value)
  return row?.slots?.filter(s => s.state === 'AVAILABLE' && !slotStarted(date.value, s.startTime, now.value)).length ?? Number(row?.remaining ?? row?.availableCount ?? 0)
})
let seq = 0
async function load() {
  const id = ++seq
  loading.value = true
  failed.value = ''
  try {
    const [storeList, slotsData] = await Promise.all([api.publicStore.stores(), api.publicStore.availability(date.value)])
    if (id !== seq) return
    stores.value = storeList || []
    availability.value = slotsData || []
    storeId.value = resolveStoreId(stores.value, storeId.value)
    if (storeId.value) selectStore(storeId.value)
  } catch (e) { if (id === seq) failed.value = e.message } finally { if (id === seq) loading.value = false }
}
function book() {
  if (!storeId.value) return ElMessage.warning('请先选择门店')
  selectStore(storeId.value)
  router.push({ path: '/booking', query: { storeId: storeId.value, date: date.value } })
}
onMounted(load)
</script>

<template>
  <div class="ml-scope-customer"><TopBar /><main class="home">
    <section class="hero">
      <div class="hero-copy"><p class="eyebrow">明亮视光 · 专业验光配镜</p><h1>让每一次选择，<br>都从清晰开始。</h1><div class="hero-actions"><el-button type="primary" size="large" @click="book">预约验光</el-button><RouterLink to="/shop"><el-button size="large">先看看镜架</el-button></RouterLink></div><div class="hero-metrics"><div><strong>标准</strong><span>验光复核</span></div><div><strong>全程</strong><span>加工状态可追踪</span></div><div><strong>本人</strong><span>健康数据仅授权可见</span></div></div></div>
      <div class="hero-visual"><span class="visual-tag">轻量纯钛 · 日常佩戴</span><img fetchpriority="high" decoding="async" :src="'/api/trade/images/frame-titanium.jpg'" alt="纯钛光学镜架产品图" /><div class="visual-caption"><span class="ml-num">01 / FRAME</span><strong>合适，比复杂更重要</strong></div></div>
    </section>

    <section class="section"><div class="section-head"><div><p class="eyebrow">SERVICE</p><h2>从预约到取镜，沿着同一条主线</h2></div><el-button link type="primary" @click="agentVisible = true">咨询配镜顾问 →</el-button></div><div class="steps"><RouterLink :to="{ path: '/booking', query: { storeId, date } }"><span class="ml-num">01</span><strong>预约验光</strong><p>门店、验光师、时段</p></RouterLink><RouterLink to="/report"><span class="ml-num">02</span><strong>查看报告</strong><p>参数与变化趋势</p></RouterLink><RouterLink to="/shop"><span class="ml-num">03</span><strong>挑选镜架</strong><p>商品、规格、库存</p></RouterLink><RouterLink to="/orders"><span class="ml-num">04</span><strong>跟踪订单</strong><p>支付、加工、取镜</p></RouterLink></div></section>

    <section class="section booking-panel"><div class="section-head"><div><p class="eyebrow">APPOINTMENT</p><h2>选择方便到店的时间</h2></div><span v-if="selectedStore" class="store-address">{{ selectedStore.address || '门店地址详见预约页' }}</span></div>
      <StateBlock v-if="loading" state="loading" /><StateBlock v-else-if="failed" state="error" :desc="failed"><el-button @click="load">重试</el-button></StateBlock>
      <div v-else class="booking-form"><label>门店<el-select v-model="storeId" size="large" placeholder="选择门店" @change="selectStore"><el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" /></el-select></label><label>验光日期<el-date-picker v-model="date" :disabled-date="pastCalendarDay" type="date" value-format="YYYY-MM-DD" size="large" :clearable="false" @change="load" /></label><div class="slot-summary"><span>当日可约号源</span><strong class="ml-num">{{ slots ? slots + " 个时段" : "暂无号源" }}</strong></div><el-button type="primary" plain size="large" @click="book">{{ slots ? "选择时段" : "查看其他日期或门店" }}</el-button></div>
    </section>

<section v-if="isCustomer" class="section quick-panel"><div><p class="eyebrow">MY OPTICAL</p><h2>我的配镜服务</h2></div><div class="quick-links"><RouterLink to="/report">我的验光 <span>报告与调阅码 →</span></RouterLink><RouterLink to="/orders">我的订单 <span>加工与取镜码 →</span></RouterLink><RouterLink to="/coupons">优惠券 <span>领券与券包 →</span></RouterLink><RouterLink to="/points">我的积分 <span>余额与流水 →</span></RouterLink><RouterLink to="/messages">服务通知 <span>预约与订单动态 →</span></RouterLink><RouterLink to="/repairs">镜架调修 <span>提交申请与查看进度 →</span></RouterLink></div></section>
    <section class="section category-panel"><RouterLink to="/shop?category=FRAME"><img loading="lazy" decoding="async" :src="'/api/trade/images/frame-tr90.jpg'" alt="TR90 镜架产品图" /><div><span>FRAME</span><h3>镜架选购</h3><p>框型 · 材质 · 场景</p></div></RouterLink><RouterLink to="/shop?category=LENS"><img loading="lazy" decoding="async" :src="'/api/trade/images/lens-zeiss.jpg'" alt="光学镜片产品图" /><div><span>LENS</span><h3>镜片选购</h3><p>折射率 · 膜层</p></div></RouterLink></section>
    <footer class="footer"><strong>明亮视光</strong><span>专业验光 · 规范加工 · 清晰交付</span><span>门店服务时间 <span class="ml-num">09:00–21:00</span></span></footer>
  </main><AgentDrawer v-model="agentVisible" :store-id="storeId" :date="date" @booked="load" preset="第一次配镜，应该怎么预约和选择镜片？" /></div>
</template>

<style scoped>
.home {
  width: min(1160px, calc(100% - 40px));
  margin: 0 auto;
}

/* ---------- Hero ---------- */
.hero {
  display: grid;
  grid-template-columns: 1.08fr 0.92fr;
  min-height: 540px;
  margin: 24px 0 72px;
  overflow: hidden;
  border-radius: 24px;
  background: #102622;
  color: #fff;
}

.hero-copy {
  display: flex;
  flex-direction: column;
  justify-content: center;
  padding: 60px;
}

.eyebrow {
  margin: 0 0 12px;
  color: #79bba9;
  font-size: 12px;
  letter-spacing: 0.12em;
}

.hero h1 {
  margin: 0;
  font-size: clamp(36px, 4.2vw, 58px);
  line-height: 1.25;
  font-weight: 600;
  letter-spacing: -0.03em;
}

.hero-actions {
  display: flex;
  gap: 10px;
  margin-top: 32px;
}

.hero-metrics {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 20px;
  margin-top: 48px;
  padding-top: 24px;
  border-top: 1px solid rgba(255, 255, 255, 0.14);
}

.hero-metrics div {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.hero-metrics strong {
  color: #fff;
  font-size: 16px;
}

.hero-metrics span {
  color: #9fbab2;
  font-size: 12px;
}

.hero-visual {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: center;
  padding: 50px 40px;
  background: #f2f4f3;
  color: #102622;
}

.hero-visual img {
  width: 100%;
  height: 340px;
  object-fit: contain;
  mix-blend-mode: multiply;
}

.visual-tag {
  position: absolute;
  top: 28px;
  left: 28px;
  color: #5f726c;
  font-size: 12px;
}

.visual-caption {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding-top: 20px;
  border-top: 1px solid #d6ddda;
}

.visual-caption span {
  color: #71817c;
  font-size: 11px;
}

.visual-caption strong {
  font-size: 14px;
  font-weight: 500;
}

/* ---------- 区块 ---------- */
.section {
  margin-bottom: 72px;
}

.section-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 24px;
}

.section h2 {
  margin: 0;
  color: #152a25;
  font-size: 26px;
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.section-head .eyebrow {
  margin-bottom: 8px;
}

.store-address {
  color: var(--ml-ink-3);
  font-size: 12px;
}

/* ---------- 服务步骤 ---------- */
.steps {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  background: var(--ml-surface);
  overflow: hidden;
}

.steps a {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 28px 24px;
  color: inherit;
  text-decoration: none;
  border-left: 1px solid var(--ml-line);
  transition: transform var(--ml-fast) var(--ml-ease),
    background-color var(--ml-fast) var(--ml-ease);
}

.steps a:first-child {
  border-left: 0;
}

.steps a:hover {
  background: var(--ml-surface-2);
  transform: translateY(-1px);
}

.steps a:active {
  transform: scale(0.985);
}

.steps span {
  color: var(--ml-brand);
  font-size: 12px;
}

.steps strong {
  font-size: 15px;
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.steps p {
  margin: 0;
  color: var(--ml-ink-3);
  font-size: 13px;
  line-height: 1.6;
}

/* ---------- 预约面板 ---------- */
.booking-panel {
  padding: 28px;
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
}

.booking-panel .section-head {
  margin-bottom: 20px;
}

.booking-form {
  display: grid;
  grid-template-columns: 1fr 1fr auto auto;
  gap: 16px;
  align-items: end;
}

.booking-form label {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 13px;
  color: var(--ml-ink-2);
}

.slot-summary {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
  padding-bottom: 10px;
}

.slot-summary span {
  color: var(--ml-ink-3);
  font-size: 12px;
}

.slot-summary strong {
  font-size: 26px;
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

/* ---------- 快捷入口 ---------- */
.quick-panel {
  display: grid;
  grid-template-columns: 1fr 2fr;
  gap: 24px;
  align-items: center;
}

.quick-links {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
}

.quick-links a {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 18px 20px;
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  color: inherit;
  text-decoration: none;
  font-size: 14px;
  font-weight: 500;
  transition: transform var(--ml-fast) var(--ml-ease),
    border-color var(--ml-fast) var(--ml-ease),
    box-shadow var(--ml-fast) var(--ml-ease);
}

.quick-links a:hover {
  transform: translateY(-1px);
  border-color: var(--ml-brand-line);
  box-shadow: var(--ml-shadow-2);
}

.quick-links a:active {
  transform: scale(0.985);
}

.quick-links span {
  color: var(--ml-ink-3);
  font-size: 12px;
  font-weight: 400;
}

/* ---------- 品类 ---------- */
.category-panel {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}

.category-panel a {
  display: grid;
  grid-template-columns: 180px 1fr;
  align-items: center;
  gap: 20px;
  padding: 20px;
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  color: inherit;
  text-decoration: none;
  transition: transform var(--ml-fast) var(--ml-ease),
    border-color var(--ml-fast) var(--ml-ease),
    box-shadow var(--ml-fast) var(--ml-ease);
}

.category-panel a:hover {
  transform: translateY(-1px);
  border-color: var(--ml-brand-line);
  box-shadow: var(--ml-shadow-2);
}

.category-panel a:active {
  transform: scale(0.985);
}

.category-panel img {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: var(--ml-radius);
}

.category-panel span {
  color: var(--ml-brand);
  font-size: 11px;
  letter-spacing: 0.08em;
}

.category-panel h3 {
  margin: 4px 0 0;
  font-size: 16px;
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.category-panel p {
  margin: 4px 0 0;
  color: var(--ml-ink-3);
  font-size: 13px;
}

/* ---------- 页脚 ---------- */
.footer {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 24px;
  padding: 36px 0 24px;
  border-top: 1px solid var(--ml-line);
  color: var(--ml-ink-3);
  font-size: 12px;
}

.footer strong {
  color: var(--ml-ink-2);
  font-size: 13px;
}

@media (max-width: 900px) {
  .hero { grid-template-columns: 1fr; }
  .hero-copy { padding: 40px; }
  .hero-visual { min-height: 360px; }
  .steps { grid-template-columns: repeat(2, 1fr); }
  .steps a:nth-child(3) { border-left: 0; border-top: 1px solid var(--ml-line); }
  .steps a:nth-child(4) { border-top: 1px solid var(--ml-line); }
  .booking-form { grid-template-columns: 1fr 1fr; }
  .slot-summary { align-items: flex-start; padding-bottom: 0; }
  .quick-panel { grid-template-columns: 1fr; }
  .category-panel { grid-template-columns: 1fr; }
}

@media (max-width: 600px) {
  .home { width: calc(100% - 24px); }
  .hero { margin-top: 12px; }
  .hero-copy { padding: 30px 24px; }
  .hero-metrics { gap: 10px; }
  .hero-visual { padding: 40px 20px; }
  .section { margin-bottom: 46px; }
  .steps, .booking-form { grid-template-columns: 1fr; }
  .steps a + a { border-left: 0; border-top: 1px solid var(--ml-line); }
  .booking-panel { padding: 24px 18px; }
  .section-head { align-items: flex-start; flex-direction: column; }
  .category-panel a { grid-template-columns: 1fr; }
  .footer { flex-direction: column; gap: 8px; }
}
</style>
