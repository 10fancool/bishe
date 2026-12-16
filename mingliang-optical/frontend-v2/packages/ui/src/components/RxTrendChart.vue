<script setup>
import { computed } from 'vue'
import { rxTrend } from './rxTrend.js'

const props = defineProps({
  records: { type: Array, default: () => [] },
  eye: { type: String, default: 'od' },
  showReminder: { type: Boolean, default: true }
})
const trend = computed(() => rxTrend(props.records, props.eye))
const points = computed(() => {
  const rows = trend.value.rows
  if (rows.length < 2) return []
  const values = rows.map(r => r.value)
  const min = Math.min(...values) - 0.25, max = Math.max(...values) + 0.25
  const span = rows.at(-1).time - rows[0].time
  return rows.map(r => ({
    ...r,
    x: 50 + 500 * (r.time - rows[0].time) / span,
    y: 126 - (r.value - min) * 108 / (max - min)
  }))
})
const path = computed(() => points.value.map((p, i) => `${i ? 'L' : 'M'} ${p.x} ${p.y}`).join(' '))
const signed = value => (value > 0 ? '+' : '') + value.toFixed(2)
</script>

<template>
  <div class="rx-trend">
    <p v-if="!points.length" class="empty">至少需要两个不同日期、已确认且可见的验光结果。</p>
    <template v-else>
      <svg viewBox="0 0 600 164" role="img" :aria-label="`${eye === 'od' ? '右眼' : '左眼'}等效球镜趋势`">
        <line x1="50" y1="126" x2="550" y2="126" class="axis" />
        <path :d="path" class="trend-line" />
        <g v-for="(point, i) in points" :key="point.date">
          <circle :cx="point.x" :cy="point.y" r="5" class="trend-dot">
            <title>{{ point.date }} · {{ point.value.toFixed(2) }} D</title>
          </circle>
          <template v-if="i === 0 || i === points.length - 1">
            <text :x="point.x" :y="point.y - 12" text-anchor="middle" class="value">{{ point.value.toFixed(2) }} D</text>
            <text :x="point.x" y="151" text-anchor="middle" class="date">{{ point.date }}</text>
          </template>
        </g>
      </svg>
      <p class="interval">{{ trend.previous.date }} 至 {{ trend.latest.date }}，相隔 {{ trend.days }} 天</p>
      <p class="change">等效球镜变化 <strong>{{ signed(trend.change) }} D</strong>，按 365 天折算
        <strong>{{ signed(trend.annual) }} D/年</strong>。</p>
      <p class="note">按图中最近两次结果折算，间隔越短，年化值越容易波动。
        <template v-if="showReminder">按最近可见结果推算，系统复查提醒参考日为 {{ trend.reminder }}（间隔 330 天）。实际复查时间请与验光师确认。</template>
      </p>
    </template>
  </div>
</template>

<style scoped>
.rx-trend { min-width: 0; padding: 8px 0; font-size: var(--ml-fs-sm); line-height: 1.65; }
svg { display: block; width: 100%; max-width: 720px; margin: 0 auto; }
.axis { stroke: var(--ml-line); }
.trend-line { fill: none; stroke: var(--ml-brand); stroke-width: 3; stroke-linejoin: round; }
.trend-dot { fill: #fff; stroke: var(--ml-brand); stroke-width: 3; }
.value, .date { fill: var(--ml-ink-2); font-size: 15px; font-family: var(--ml-font-num); }
.date { font-size: 14px; }
p { margin: 4px 0; }
.empty, .interval, .note { color: var(--ml-ink-2); }
.change strong { color: var(--ml-brand); white-space: nowrap; }
</style>
