<script setup>
import { ref, watch } from 'vue'
import { api } from '@/session'

const props = defineProps({ period: { type: Object, required: true } })
const metrics = ref(null)
const loading = ref(false)
const failed = ref('')

const percent = (value) => (value == null || value === '' ? '—' : `${Number(value).toFixed(1)}%`)
const latency = (value) => (value == null || value === '' ? '—' : `${Math.round(Number(value))} ms`)

watch(() => [props.period.dateFrom, props.period.dateTo, props.period.refresh], async ([dateFrom, dateTo], _, onCleanup) => {
  if (!dateFrom || !dateTo) return
  let current = true
  onCleanup(() => { current = false })
  loading.value = true
  failed.value = ''
  metrics.value = null
  try {
    const value = await api.agent.metrics({ dateFrom, dateTo })
    if (current) metrics.value = value
  } catch (e) {
    if (current) failed.value = e?.message || '智能体统计加载失败'
  } finally {
    if (current) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <section class="agent-metrics" aria-label="智能体运行统计" :aria-busy="loading">
    <header>
      <h2>智能体运行统计</h2>
      <p>统计所选期间内的对话轨迹；工具成功率按包含工具调用的对话成功数计算，预约转化按智能顾问确认提交的来源统计。</p>
    </header>
    <p v-if="failed" class="failed">{{ failed }}</p>
    <dl v-else class="metric-list">
      <div><dt>对话次数</dt><dd>{{ metrics ? metrics.chats : '—' }}</dd></div>
      <div><dt>会话数</dt><dd>{{ metrics ? metrics.sessions : '—' }}</dd></div>
      <div><dt>平均响应时间</dt><dd>{{ metrics ? latency(metrics.avgLatencyMs) : '—' }}</dd></div>
      <div><dt>工具调用次数</dt><dd>{{ metrics ? metrics.toolCalls : '—' }}</dd></div>
      <div><dt>工具执行成功率</dt><dd>{{ metrics ? percent(metrics.toolSuccessRate) : '—' }}</dd></div>
      <div><dt>对话成功率</dt><dd>{{ metrics ? percent(metrics.successRate) : '—' }}</dd></div>
      <div><dt>模型降级次数</dt><dd>{{ metrics ? metrics.fallbackCount : '—' }}</dd></div>
      <div><dt>预约转化数量</dt><dd>{{ metrics ? metrics.appointmentConversions : '—' }}</dd></div>
      <div><dt>预约转化率</dt><dd>{{ metrics ? percent(metrics.conversionRate) : '—' }}</dd></div>
    </dl>
  </section>
</template>

<style scoped>
.agent-metrics { margin-block: 16px; }
.agent-metrics header { display: flex; flex-wrap: wrap; align-items: baseline; gap: 4px 16px; }
.agent-metrics h2 { margin: 0; font-size: 15px; font-weight: 600; letter-spacing: var(--ml-tracking-title); }
.agent-metrics p { margin: 0; color: var(--ml-ink-3); font-size: 12px; }
.metric-list { display: grid; grid-template-columns: repeat(auto-fit, minmax(125px, 1fr)); gap: 14px; margin: 12px 0 0; }
.metric-list div { border: 1px solid var(--ml-line); border-radius: 12px; padding: 12px; background: var(--ml-surface); }
dt { font-size: 12px; color: var(--ml-ink-3); }
dd { margin: 4px 0 0; font-size: 18px; font-weight: 600; font-variant-numeric: tabular-nums; }
.failed { margin-top: 8px; color: var(--ml-danger); font-size: 12px; }
</style>
