<script setup>
import { useReportPeriod } from '@/reportPeriod'
import ReportPeriod from '@/components/ReportPeriod.vue'
import ReportMetrics from '@/components/ReportMetrics.vue'
import AgentMetrics from '@/components/AgentMetrics.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import CompensationTasks from '@/components/CompensationTasks.vue'
import { ADMIN_VIEWS, orderStatus, money } from '@ml/shared'
import { api, session } from '@/session'

const chartError = ref(false)
const loading = ref(false)
const failed = ref('')
const summary = ref(null)
let seq = 0
const { range, params, daily, days } = useReportPeriod(summary)
const compare = ref([])
const stores = ref([])
const dailyEl = ref(null), storeEl = ref(null), categoryEl = ref(null), statusEl = ref(null)
const charts = []
const isOps = computed(() => session.view === ADMIN_VIEWS.OPS.key)
const total = computed(() => summary.value?.total || {})
const storeName = (id) => stores.value.find((s) => s.id === id)?.name || `门店 ${id}`

async function load() {
  const id = ++seq
  charts.splice(0).forEach(chart => chart.dispose())
  chartError.value = false
  if (!isOps.value) { loading.value = false; return }
  loading.value = true
  failed.value = ''
  try {
    const [s, c, storeList] = await Promise.all([
      api.report.dashboard(params.value), api.report.storeCompare(), api.store.list()
    ])
    if (id !== seq) return
    summary.value = s
    compare.value = c || []
    stores.value = storeList || []
    // 图表容器位于 v-else 分支；先退出加载态，再等待 DOM 挂载后初始化。
    loading.value = false
    await nextTick()
    if (id === seq && dailyEl.value) await loadCharts(id)
  } catch (e) {
    if (id === seq) { summary.value = null; failed.value = e.message }
  } finally { if (id === seq) loading.value = false }
}
async function loadCharts(id) {
  try {
    const { init } = await import('@/dashboardCharts')
    if (id === seq && dailyEl.value) renderCharts(init)
  } catch {
    if (id === seq) chartError.value = true
  }
}
function renderCharts(init) {
  function makeChart(el, option) {
    if (!el) return
    const chart = init(el)
    chart.setOption({ animationDuration: 500, color: ['#0e8f74', '#df9b18', '#5b8ff9', '#9c7bea', '#c43e1c'], ...option })
    charts.push(chart)
  }
  charts.splice(0).forEach((chart) => chart.dispose())
  const trend = daily.value
  makeChart(dailyEl.value, {
    title: { text: '营收与订单趋势', textStyle: { fontSize: 15, fontWeight: 600, color: '#14161a' } }, tooltip: { trigger: 'axis' }, legend: { top: 0, right: 0 },
    grid: { left: 55, right: 45, top: 50, bottom: 35 }, xAxis: { type: 'category', data: trend.map((d) => String(d.day).slice(5)) },
    yAxis: [{ type: 'value', name: '营收' }, { type: 'value', name: '订单' }],
    series: [{ name: '营收', type: 'line', smooth: true, areaStyle: { opacity: .08 }, data: trend.map((d) => d.amount) }, { name: '订单数', type: 'bar', yAxisIndex: 1, data: trend.map((d) => d.orders) }]
  })
  const storeData = summary.value?.stores || []
  makeChart(storeEl.value, {
    title: { text: '门店营收对比', textStyle: { fontSize: 15, fontWeight: 600, color: '#14161a' } }, tooltip: { trigger: 'axis' }, grid: { left: 16, right: 30, top: 50, bottom: 30, containLabel: true },
    xAxis: { type: 'value' }, yAxis: { type: 'category', data: storeData.map((d) => storeName(d.storeId)).reverse() },
    series: [{ type: 'bar', barMaxWidth: 22, data: storeData.map((d) => d.amount).reverse() }]
  })
  makeChart(categoryEl.value, {
    title: { text: '品类贡献', textStyle: { fontSize: 15, fontWeight: 600, color: '#14161a' } }, tooltip: { trigger: 'item' }, legend: { bottom: 0 },
    series: [{ type: 'pie', radius: ['42%', '68%'], center: ['50%', '48%'], label: { formatter: '{b}\n{d}%' }, data: (summary.value?.categories || []).map((d) => ({ name: d.category === 'FRAME' ? '镜架' : d.category === 'LENS' ? '镜片' : d.category, value: d.amount })) }]
  })
  const statuses = summary.value?.orderStatus || []
  makeChart(statusEl.value, {
    title: { text: '订单状态（按创建日）', textStyle: { fontSize: 15, fontWeight: 600, color: '#14161a' } }, tooltip: { trigger: 'item' }, legend: { bottom: 0 },
    series: [{ type: 'pie', radius: '62%', center: ['50%', '46%'], data: statuses.map(row => ({ name: orderStatus(row.status), value: row.orders })) }]
  })
}
function resize() { charts.forEach((chart) => chart.resize()) }
watch(() => session.view, load)
onMounted(() => { load(); window.addEventListener('resize', resize) })
onBeforeUnmount(() => { seq++; window.removeEventListener('resize', resize); charts.forEach((chart) => chart.dispose()) })
</script>

<template>
  <div class="dashboard">
    <CompensationTasks />
    <template v-if="isOps">
      <div class="admin-actions">
        <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD" :clearable="false" @change="load" />
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
      <ReportPeriod :summary="summary" />
      <ReportMetrics v-if="summary" :period="{ ...params, refresh: seq }" />
      <AgentMetrics v-if="summary" :period="{ ...params, refresh: seq }" />
      <div v-if="summary && !loading" class="kpi-grid">
        <div class="kpi"><span>{{ days }} 日实付营收</span><strong class="ml-num">{{ money(total.totalAmount) }}</strong></div>
        <div class="kpi"><span>成交订单</span><strong class="ml-num">{{ total.totalOrders || 0 }}</strong><small>{{ summary?.scope || '全部门店' }}</small></div>
        <div class="kpi"><span>客单价</span><strong class="ml-num">{{ money(total.avgAmount) }}</strong></div>
        <div class="kpi"><span>覆盖门店</span><strong class="ml-num">{{ stores.length }}</strong><small><span class="ml-num">{{ summary?.stores?.length || 0 }}</span> 家有成交记录</small></div>
      </div>
      <StateBlock v-if="loading" state="loading" title="正在汇总经营数据…" />
      <StateBlock v-else-if="failed" state="error" title="经营看板加载失败" :desc="failed"><el-button type="primary" @click="load">重试</el-button></StateBlock>
      <template v-else>
        <StateBlock v-if="!daily.length && !summary?.orderStatus?.length" title="所选日期内暂无成交或新建订单" />
        <StateBlock v-else-if="chartError" state="error" title="图表加载失败，可先查看门店对比"><el-button @click="load">重试</el-button></StateBlock>
        <div v-else class="chart-grid">
          <div class="chart-card wide"><div ref="dailyEl" class="chart" /></div>
          <div class="chart-card"><div ref="storeEl" class="chart" /></div>
          <div class="chart-card"><div ref="categoryEl" class="chart" /></div>
          <div class="chart-card"><div ref="statusEl" class="chart" /></div>
        </div>
        <el-card shadow="never" class="compare-card"><template #header><h3>门店经营对比（固定今日与近 7 日）</h3></template><el-table :data="compare" stripe><el-table-column label="门店" min-width="180"><template #default="{ row }">{{ storeName(row.storeId) }}</template></el-table-column><el-table-column prop="todayOrders" label="今日订单" align="right" class-name="ml-num" /><el-table-column label="今日营收" align="right"><template #default="{ row }"><span class="ml-num">{{ money(row.todayAmount) }}</span></template></el-table-column><el-table-column prop="weekOrders" label="近 7 日订单" align="right" class-name="ml-num" /><el-table-column label="近 7 日营收" align="right"><template #default="{ row }"><span class="ml-num">{{ money(row.weekAmount) }}</span></template></el-table-column><el-table-column prop="customers" label="成交会员" align="right" class-name="ml-num" /></el-table></el-card>
      </template>
    </template>
    <div v-else class="platform-grid">
      <el-card v-for="card in [
        ['服务与注册', 'Gateway · 1 网关 + 5 业务服务 · Nacos'],
        ['权限与菜单', '角色 · 菜单 · 接口与数据范围'],
        ['安全与审计', '操作者 · IP · Trace ID'],
        ['可观测与降级', '链路号贯穿 · 熔断降级']
      ]" :key="card[0]" shadow="never"><h3>{{ card[0] }}</h3><p>{{ card[1] }}</p></el-card>
    </div>
  </div>
</template>

<style scoped>
.kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; margin-bottom: 16px; }
.kpi { padding: 20px; border: 1px solid var(--ml-line); border-radius: var(--ml-radius); background: #fff; transition: transform var(--ml-fast) var(--ml-ease), border-color var(--ml-fast) var(--ml-ease), box-shadow var(--ml-fast) var(--ml-ease); }
.kpi:hover { transform: translateY(-1px); border-color: var(--ml-brand-line); box-shadow: var(--ml-shadow-2); }
.kpi span { color: var(--ml-ink-3); font-size: 13px; }.kpi strong { display: block; margin: 10px 0 6px; font-size: 26px; font-weight: 600; letter-spacing: var(--ml-tracking-title); }.kpi small { color: var(--ml-ink-3); font-size: 12px; }
.chart-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }.chart-card { min-width: 0; padding: 12px; border: 1px solid var(--ml-line); border-radius: var(--ml-radius); background: #fff; }.chart-card.wide { grid-column: span 2; }.chart { height: 300px; }.wide .chart { height: 320px; }
.compare-card { margin-top: 16px; border: 1px solid var(--ml-line); border-radius: var(--ml-radius); }
.compare-card :deep(.el-card__header) { padding: 14px 16px; }
.compare-card :deep(.el-card__header h3) { margin: 0; font-size: 15px; font-weight: 600; letter-spacing: var(--ml-tracking-title); }
.platform-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
.platform-grid :deep(.el-card) { border: 1px solid var(--ml-line); border-radius: var(--ml-radius); }
.platform-grid h3 { margin: 0 0 10px; font-size: 15px; font-weight: 600; letter-spacing: var(--ml-tracking-title); }
.platform-grid p { margin: 0; color: var(--ml-ink-3); font-size: 12px; line-height: 1.8; }
@media (max-width: 1000px) { .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 760px) { .chart-grid, .platform-grid { grid-template-columns: 1fr; }.chart-card.wide { grid-column: auto; } }
@media (max-width: 560px) { .kpi-grid { grid-template-columns: 1fr; } .admin-actions { display: flex; flex-wrap: wrap; gap: 8px; } }
</style>
