<script setup>
import { computed, ref, watch } from 'vue'
import { money } from '@ml/shared'
import { api } from '@/session'

const props = defineProps({ period: { type: Object, required: true } })
const metrics = ref(null)
const visits = ref(null)
const newMembers = ref(null)
const inventory = ref(null)
const loading = ref(false)
const payments = computed(() => metrics.value?.payments || {})
const alerts = computed(() => inventory.value?.reduce((sum, row) =>
  sum + Number(row.lowStock || 0) + Number(row.outOfStock || 0), 0))

function ratio(numerator, denominator) {
  return Number(denominator) > 0 ? (100 * numerator / denominator).toFixed(1) + '%' : '—'
}

function change(current, previous) {
  return ratio(Number(current) - Number(previous), previous)
}

watch(() => [props.period.dateFrom, props.period.dateTo, props.period.refresh], async ([dateFrom, dateTo], _, onCleanup) => {
  if (!dateFrom || !dateTo) return
  let current = true
  onCleanup(() => { current = false })
  loading.value = true
  metrics.value = visits.value = newMembers.value = inventory.value = null
  const params = { dateFrom, dateTo }
  const results = await Promise.allSettled([
    api.report.metrics(params), api.appointment.visitMetrics(params), api.member.newToday(), api.inventory.overview()
  ])
  if (!current) return
  const [trade, appointment, member, storeStock] = results.map(result => result.status === 'fulfilled' ? result.value : null)
  metrics.value = trade
  visits.value = appointment
  newMembers.value = member
  inventory.value = storeStock
  loading.value = false
}, { immediate: true })
</script>

<template>
  <section class="metrics" aria-label="经营指标" :aria-busy="loading">
    <dl class="metric-list">
      <div><dt>今日营收</dt><dd>{{ metrics ? money(metrics.today.totalAmount) : '—' }}</dd></div>
      <div><dt>今日成交订单</dt><dd>{{ metrics?.today?.totalOrders ?? (metrics ? 0 : '—') }}</dd></div>
      <div><dt>今日客单价</dt><dd>{{ metrics ? money(metrics.today.avgAmount) : '—' }}</dd></div>
      <div><dt>今日新增会员</dt><dd>{{ newMembers ?? '—' }}</dd></div>
      <div><dt>本月营收</dt><dd>{{ metrics ? money(metrics.monthToDate) : '—' }}</dd></div>
      <div><dt>月度同比</dt><dd>{{ change(metrics?.monthToDate, metrics?.previousYearToDate) }}</dd></div>
      <div><dt>月度环比</dt><dd>{{ change(metrics?.monthToDate, metrics?.previousMonthToDate) }}</dd></div>
      <div><dt>预约到店率</dt><dd>{{ ratio(visits?.attended, visits?.appointments) }}</dd></div>
      <div><dt>订单完成率</dt><dd>{{ ratio(payments.finishedOrders, payments.paidOrders) }}</dd></div>
      <div><dt>退款率</dt><dd>{{ ratio(payments.refundedOrders, payments.paidOrders) }}</dd></div>
      <div><dt>平均加工周期</dt><dd>{{ metrics?.averageLabHours == null ? '—' : Number(metrics.averageLabHours).toFixed(1) + ' 小时' }}</dd></div>
      <div><dt>库存预警</dt><dd>{{ alerts ?? '—' }}</dd></div>
    </dl>
    <p class="basis">同比、环比均比较截至同一天的月累计营收。到店率按已结束的预约日期统计并排除取消。完成率和退款率按所选区间的已支付订单计算。加工周期按区间内到店工序的实际完成时间统计。</p>
    <el-card v-if="metrics" shadow="never">
      <template #header><strong>区间金额对账</strong></template>
      <p class="basis">按支付日期筛选，汇总同一批订单的实付及已退款金额。</p>
      <dl class="metric-list">
        <div><dt>商品原额</dt><dd>{{ money(payments.gross) }}</dd></div>
        <div><dt>优惠券及积分抵扣</dt><dd>{{ money(payments.discounts) }}</dd></div>
        <div><dt>实付金额</dt><dd>{{ money(payments.collected) }}</dd></div>
        <div><dt>已退款金额</dt><dd>{{ money(payments.refunded) }}</dd></div>
        <div><dt>净营收</dt><dd>{{ money(payments.collected - payments.refunded) }}</dd></div>
      </dl>
    </el-card>
    <el-card v-if="metrics?.productRanking?.length" class="ranking" shadow="never">
      <template #header><strong>商品销量前十</strong></template>
      <el-table :data="metrics.productRanking" size="small">
        <el-table-column prop="skuName" label="商品规格" min-width="140" />
        <el-table-column prop="quantity" label="销量" width="90" align="right" />
      </el-table>
    </el-card>
  </section>
</template>

<style scoped>
.metrics { margin-block: 16px; }
.metric-list { display: grid; grid-template-columns: repeat(auto-fit, minmax(125px, 1fr)); gap: 14px; margin: 0; }
.metric-list div { border: 1px solid var(--ml-line); border-radius: 12px; padding: 12px; background: var(--ml-surface); }
dt, .basis { font-size: 12px; color: var(--ml-ink-3); }
dd { margin: 4px 0 0; font-size: 18px; font-weight: 600; font-variant-numeric: tabular-nums; }
.ranking { margin-top: 14px; }
</style>
