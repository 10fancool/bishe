<script setup>
import { useReportPeriod } from '@/reportPeriod'
import ReportPeriod from '@/components/ReportPeriod.vue'
import { computed, onMounted, ref } from 'vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { money, orderStatus } from '@ml/shared'
import { api } from '@/session'

const loading = ref(false)
const failed = ref('')
const summary = ref(null)
let seq = 0
const { range, params, daily, days } = useReportPeriod(summary)
const compare = ref([])
const stores = ref([])

const storeDirectory = computed(() => {
  const map = new Map()
  for (const store of stores.value) map.set(store.id, store.name)
  return map
})

const total = computed(() => summary.value?.total || {})
const categories = computed(() => summary.value?.categories || [])

const dailyAvg = computed(() => Number(total.value.totalAmount || 0) / days.value)

const compareRows = computed(() =>
  compare.value.map((item) => ({
    ...item,
    storeName: storeDirectory.value.get(item.storeId) || `门店 ${item.storeId ?? '—'}`
  }))
)

const maxTodayAmount = computed(() =>
  Math.max(1, ...compareRows.value.map((row) => Number(row.todayAmount) || 0))
)
const maxWeekAmount = computed(() =>
  Math.max(1, ...compareRows.value.map((row) => Number(row.weekAmount) || 0))
)
const maxDailyAmount = computed(() =>
  Math.max(1, ...daily.value.map((row) => Number(row.amount) || 0))
)

const barWidth = (value, max) => `${Math.max(3, Math.min(100, ((Number(value) || 0) / max) * 100))}%`
const categoryLabel = (code) =>
  ({ FRAME: '镜架', LENS: '镜片' }[code] || code || '其他')

async function load() {
  const id = ++seq
  loading.value = true
  failed.value = ''
  try {
    const [summaryData, compareData, storeRows] = await Promise.all([
      api.report.summary(params.value),
      api.report.storeCompare(),
      api.store.list().catch(() => [])
    ])
    if (id !== seq) return
    summary.value = summaryData || null
    compare.value = compareData || []
    stores.value = storeRows || []
  } catch (error) {
    if (id !== seq) return
    failed.value = error?.message || '报表加载失败'
    summary.value = null
    compare.value = []
  } finally {
    if (id === seq) loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-date-picker
          v-model="range" :clearable="false"
          type="daterange"
          value-format="YYYY-MM-DD"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          style="width: 260px"
          @change="load"
        />
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <StateBlock v-if="failed" state="error" :desc="failed">
      <el-button size="small" @click="load">重试</el-button>
    </StateBlock>

    <template v-else>
      <ReportPeriod :summary="summary" />
      <div class="kpi-grid" v-loading="loading">
        <div class="kpi">
          <span class="label">成交订单</span>
          <strong class="value">{{ Number(total.totalOrders || 0) }}<small>单</small></strong>
        </div>
        <div class="kpi">
          <span class="label">实付营收</span>
          <strong class="value">{{ money(total.totalAmount) }}</strong>
        </div>
        <div class="kpi">
          <span class="label">客单价</span>
          <strong class="value">{{ money(total.avgAmount) }}</strong>
        </div>
        <div class="kpi">
          <span class="label">日均营收</span>
          <strong class="value">{{ money(dailyAvg) }}</strong>
        </div>
      </div>

      <div class="admin-panel">
        <div class="admin-panel-head">
          <h3>订单当前状态（按创建日期）</h3>
        </div>
        <el-table :data="summary?.orderStatus || []" empty-text="区间内无新建订单">
          <el-table-column label="订单状态"><template #default="{ row }">{{ orderStatus(row.status) }}</template></el-table-column>
          <el-table-column label="订单数" prop="orders" align="right" />
          <el-table-column label="其中处理中" prop="processing" align="right" />
        </el-table>
      </div>
      <div class="admin-panel">
        <div class="admin-panel-head"><h3>区间门店实付营收</h3></div>
        <el-table :data="summary?.stores || []" empty-text="区间内无成交记录">
          <el-table-column label="门店"><template #default="{ row }">{{ storeDirectory.get(row.storeId) || "门店 " + row.storeId }}</template></el-table-column>
          <el-table-column label="成交订单" prop="orders" align="right" />
          <el-table-column label="实付金额" align="right"><template #default="{ row }">{{ money(row.amount) }}</template></el-table-column>
        </el-table>
      </div>
      <div class="admin-panel">
        <div class="admin-panel-head">
          <h3>门店营收对比（固定今日与近 7 日）</h3>
        </div>
        <div class="admin-panel-body">
          <el-table :data="compareRows" v-loading="loading" empty-text="暂无已支付订单数据">
            <el-table-column label="门店" min-width="150">
              <template #default="{ row }">{{ row.storeName }}</template>
            </el-table-column>
            <el-table-column label="今日订单" width="96" class-name="ml-num">
              <template #default="{ row }">{{ Number(row.todayOrders || 0) }}</template>
            </el-table-column>
            <el-table-column label="今日营收" width="120">
              <template #default="{ row }">
                <span class="ml-num">{{ money(row.todayAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="近 7 日订单" width="108" class-name="ml-num">
              <template #default="{ row }">{{ Number(row.weekOrders || 0) }}</template>
            </el-table-column>
            <el-table-column label="近 7 日营收" width="126">
              <template #default="{ row }">
                <span class="ml-num">{{ money(row.weekAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="成交会员" width="90" class-name="ml-num">
              <template #default="{ row }">{{ Number(row.customers || 0) }}</template>
            </el-table-column>
            <el-table-column label="今日营收占比" min-width="180">
              <template #default="{ row }">
                <div class="cell-bar">
                  <div class="admin-bar-track">
                    <div
                      class="admin-bar-fill"
                      :style="{ width: barWidth(row.todayAmount, maxTodayAmount) }"
                    />
                  </div>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>

      <div class="grid-2">
        <div class="admin-panel">
          <div class="admin-panel-head">
            <h3>近 7 日营收（按门店）</h3>
            <span class="more">单位：元</span>
          </div>
          <div class="admin-panel-body">
            <div v-if="compareRows.length" class="admin-bar-list">
              <div v-for="row in compareRows" :key="row.storeId" class="admin-bar-row">
                <span class="name">{{ row.storeName }}</span>
                <div class="admin-bar-track">
                  <div
                    class="admin-bar-fill"
                    :style="{ width: barWidth(row.weekAmount, maxWeekAmount) }"
                  />
                </div>
                <span class="value">{{ money(row.weekAmount) }}</span>
              </div>
            </div>
            <StateBlock v-else state="empty" title="暂无门店营收数据" />
          </div>
        </div>

        <div class="admin-panel">
          <div class="admin-panel-head">
            <h3>品类实付分摊</h3>
          </div>
          <div class="admin-panel-body">
            <div v-if="categories.length" class="admin-bar-list">
              <div v-for="item in categories" :key="item.category" class="admin-bar-row">
                <span class="name">{{ categoryLabel(item.category) }}</span>
                <div class="admin-bar-track">
                  <div
                    class="admin-bar-fill"
                    :style="{
                      width: barWidth(
                        item.amount,
                        Math.max(1, ...categories.map((one) => Number(one.amount) || 0))
                      )
                    }"
                  />
                </div>
                <span class="value">{{ money(item.amount) }}<br>{{ item.qty || 0 }} 件<br>折前 {{ money(item.grossAmount) }}</span>
              </div>
            </div>
            <StateBlock v-else state="empty" title="暂无品类销售数据" />
          </div>
        </div>
      </div>

      <div class="admin-panel">
        <div class="admin-panel-head">
          <h3>每日营收趋势</h3>
          <span class="more">共 {{ days }} 天，{{ daily.length }} 天有成交</span>
        </div>
        <div class="admin-panel-body">
          <div v-if="daily.length" class="trend" v-loading="loading">
            <div v-for="item in daily" :key="item.day" class="trend-col">
              <span class="trend-value">{{ money(item.amount) }}</span>
              <div class="trend-body">
                <i :style="{ height: barWidth(item.amount, maxDailyAmount) }" />
              </div>
              <span class="trend-day">{{ String(item.day || '').slice(5) }}</span>
            </div>
          </div>
          <StateBlock v-else state="empty" title="所选区间内暂无营收" />
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--ml-gap-3);
}

.kpi {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: var(--ml-gap-4);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius);
  transition: transform var(--ml-fast) var(--ml-ease),
    border-color var(--ml-fast) var(--ml-ease),
    box-shadow var(--ml-fast) var(--ml-ease);
}

.kpi:hover {
  transform: translateY(-1px);
  border-color: var(--ml-brand-line);
  box-shadow: var(--ml-shadow-2);
}

.kpi .label {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.kpi .value {
  font-size: var(--ml-fs-2xl);
  font-weight: 500;
  line-height: 1.1;
  font-family: var(--ml-font-num);
  font-variant-numeric: tabular-nums;
}

.kpi .value small {
  margin-left: 4px;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--ml-gap-3);
}

@media (max-width: 1200px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .grid-2 {
    grid-template-columns: 1fr;
  }
}

.cell-bar {
  display: flex;
  align-items: center;
}

.cell-bar .admin-bar-track {
  flex: 1;
}

.trend {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  height: 190px;
  overflow-x: auto;
}

.trend-col {
  flex: 1;
  min-width: 76px;
  display: flex;
  flex-direction: column;
  align-items: center;
  height: 100%;
}

.trend-value {
  font-size: 10px;
  color: var(--ml-ink-3);
  margin-bottom: 4px;
  white-space: nowrap;
  font-family: var(--ml-font-num);
  font-variant-numeric: tabular-nums;
}

.trend-body {
  flex: 1;
  width: 100%;
  display: flex;
  align-items: flex-end;
}

.trend-body i {
  display: block;
  width: 100%;
  min-height: 3px;
  border-radius: 4px 4px 0 0;
  background: linear-gradient(180deg, #66aaa3, var(--ml-brand));
}

.trend-day {
  margin-top: 6px;
  font-size: 10px;
  color: var(--ml-ink-3);
  white-space: nowrap;
}
@media (max-width: 560px) { .kpi-grid, .grid-2 { grid-template-columns: minmax(0, 1fr); } .admin-actions { flex-wrap: wrap; } }
</style>
