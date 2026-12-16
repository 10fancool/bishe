<script setup>
import { computed } from 'vue'
import HandoffLink from '@/components/HandoffLink.vue'
import {
  diopter,
  equivalentSphere,
  formStatus,
  reviewStatus,
  riskLevel
} from '@ml/shared'
import { elTagType } from '@/utils'

const props = defineProps({ result: { type: Object, required: true } })
const risk = computed(() => riskLevel(props.result.riskLevel))
</script>

<template>
  <section class="panel">
    <div class="panel-head">
      <h2>提交结果 · {{ result.recordNo }}</h2>
      <span class="sub">{{ formStatus(result.formStatus) }}</span>
    </div>
    <div class="panel-body">
      <el-alert v-if="result.reviewStatus === 'PENDING'" type="warning" :closable="false" show-icon
        title="高风险处方已转店长复核，待复核不得下单" :description="result.riskReason || '命中高风险质控规则'"
        style="margin-bottom: 12px" />
      <el-alert v-else-if="result.reviewStatus === 'REJECTED'" type="error" :closable="false" show-icon
        title="该处方已被店长驳回，请重新验光后再下单" :description="result.reviewRemark || ''"
        style="margin-bottom: 12px" />
      <el-alert v-else-if="result.reviewStatus === 'APPROVED'" type="success" :closable="false" show-icon
        title="复核通过，可用于下单" style="margin-bottom: 12px" />
      <HandoffLink v-if="result.reviewStatus === 'PENDING' && result.id"
        :to="{ path: '/review', query: { recordId: result.id } }" :can-open="false"
        label="打开处方复核" copy-label="复制处方复核链接" />
      <div class="detail-grid">
        <div class="kv"><span>风险等级</span><strong>
          <el-tag size="small" :type="elTagType(risk.tone)">{{ risk.label || '—' }}</el-tag>
        </strong></div>
        <div class="kv"><span>复核状态</span><strong>{{ reviewStatus(result.reviewStatus) }}</strong></div>
        <div class="kv"><span>风险原因</span><strong>{{ result.riskReason || '无' }}</strong></div>
        <div class="kv"><span>验配提示</span><strong>{{ result.fittingFlag || '无' }}</strong></div>
        <div class="kv"><span>右眼等效球镜</span>
          <strong class="ml-num">{{ diopter(equivalentSphere(result.odSph, result.odCyl)) }}</strong></div>
        <div class="kv"><span>左眼等效球镜</span>
          <strong class="ml-num">{{ diopter(equivalentSphere(result.osSph, result.osCyl)) }}</strong></div>
      </div>
    </div>
  </section>
</template>
