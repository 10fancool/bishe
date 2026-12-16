<script setup>
import { money } from '@ml/shared'
defineProps({ summary: Object })
</script>

<template>
  <div v-if="summary" class="period">
    <strong>{{ summary.dateFrom }} 至 {{ summary.dateTo }}（含首尾两天）</strong>
    <div>营收按支付时间统计实付金额，排除已取消和已退款订单。退款会调整历史营收。订单状态按创建时间统计，显示当前状态。</div>
    <div>积分抵扣 {{ money(summary.total?.pointsDiscount) }}　优惠券抵扣 {{ money(summary.total?.couponDiscount) }}</div>
  </div>
</template>

<style scoped>
.period { font-size: 13px; line-height: 1.8; color: var(--ml-ink-2); margin: 12px 0 16px; }
</style>
