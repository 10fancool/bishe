<script setup>
import StateBlock from '@ml/ui/components/StateBlock.vue'
import {
  axisText,
  dateText,
  diopter,
  equivalentSphere,
  examTypeLabel,
  formStatus,
  reviewStatus,
  riskLevel
} from '@ml/shared'
import { elTagType } from '@/utils'

defineProps({
  modelValue: { type: Boolean, default: false },
  record: { type: Object, default: null },
  loading: { type: Boolean, default: false },
  failed: { type: String, default: '' },
  canCorrect: { type: Boolean, default: false }
})
const emit = defineEmits(['update:modelValue', 'retry', 'correct'])
</script>

<template>
  <el-drawer :model-value="modelValue" title="处方详情（只读）" size="560px"
    @update:model-value="value => emit('update:modelValue', value)">
    <StateBlock v-if="loading" state="loading" />
    <StateBlock v-else-if="failed" state="error" :desc="failed">
      <el-button size="small" @click="emit('retry')">重试</el-button>
    </StateBlock>
    <template v-else-if="record">
      <p v-if="record.superseded">已有更正版本，本记录仅供历史核对。</p>
      <el-button v-else-if="canCorrect && record.formStatus !== 'DRAFT'" @click="emit('correct')">更正处方</el-button>
      <p v-if="record.supersedesId">更正自 #{{ record.supersedesId }} · {{ record.correctionReason }}</p>
      <div class="detail-head">
        <div>
          <h3 class="ml-num">{{ record.recordNo }}</h3>
          <p class="muted"><span class="ml-num">{{ dateText(record.examDate) }}</span> · {{ examTypeLabel(record.examType) }}</p>
        </div>
        <el-tag :type="elTagType(riskLevel(record.riskLevel).tone)">{{ riskLevel(record.riskLevel).label }}</el-tag>
      </div>
      <div class="detail-grid" style="margin-top: 12px">
        <div class="kv"><span>处方状态</span><strong>{{ formStatus(record.formStatus) }}</strong></div>
        <div class="kv"><span>复核状态</span><strong>{{ reviewStatus(record.reviewStatus) }}</strong></div>
        <div class="kv"><span>风险原因</span><strong>{{ record.riskReason || '无' }}</strong></div>
        <div class="kv"><span>验配提示</span><strong>{{ record.fittingFlag || '无' }}</strong></div>
        <div class="kv"><span>有效期至</span><strong class="ml-num">{{ dateText(record.validUntil) }}</strong></div>
        <div class="kv"><span>验光师</span><strong>{{ record.ownerName || record.optometristId || '—' }}</strong></div>
      </div>
      <h4 class="section-title">右眼 OD</h4>
      <div class="detail-grid">
        <div class="kv"><span>SPH 球镜</span><strong class="ml-num">{{ diopter(record.odSph) }}</strong></div>
        <div class="kv"><span>CYL 柱镜</span><strong class="ml-num">{{ diopter(record.odCyl) }}</strong></div>
        <div class="kv"><span>AXIS 轴位</span><strong class="ml-num">{{ axisText(record.odAxis) }}</strong></div>
        <div class="kv"><span>ADD 下加光</span><strong class="ml-num">{{ diopter(record.odAdd) }}</strong></div>
        <div class="kv"><span>VA 视力</span><strong>{{ record.odVa || '—' }}</strong></div>
        <div class="kv"><span>等效球镜</span><strong class="ml-num">{{ diopter(equivalentSphere(record.odSph, record.odCyl)) }}</strong></div>
      </div>
      <h4 class="section-title">左眼 OS</h4>
      <div class="detail-grid">
        <div class="kv"><span>SPH 球镜</span><strong class="ml-num">{{ diopter(record.osSph) }}</strong></div>
        <div class="kv"><span>CYL 柱镜</span><strong class="ml-num">{{ diopter(record.osCyl) }}</strong></div>
        <div class="kv"><span>AXIS 轴位</span><strong class="ml-num">{{ axisText(record.osAxis) }}</strong></div>
        <div class="kv"><span>ADD 下加光</span><strong class="ml-num">{{ diopter(record.osAdd) }}</strong></div>
        <div class="kv"><span>VA 视力</span><strong>{{ record.osVa || '—' }}</strong></div>
        <div class="kv"><span>等效球镜</span><strong class="ml-num">{{ diopter(equivalentSphere(record.osSph, record.osCyl)) }}</strong></div>
      </div>
      <h4 class="section-title">瞳距 / 眼压</h4>
      <div class="detail-grid">
        <div class="kv"><span>PD 双眼</span><strong class="ml-num">{{ record.pd ?? '—' }}</strong></div>
        <div class="kv"><span>PD_OD / PD_OS</span><strong class="ml-num">{{ record.pdOd ?? '—' }} / {{ record.pdOs ?? '—' }}</strong></div>
        <div class="kv"><span>PH_OD / PH_OS</span><strong class="ml-num">{{ record.phOd ?? '—' }} / {{ record.phOs ?? '—' }}</strong></div>
        <div class="kv"><span>IOP_OD / IOP_OS</span><strong class="ml-num">{{ record.iopOd ?? '—' }} / {{ record.iopOs ?? '—' }}</strong></div>
      </div>
      <h4 v-if="record.remark" class="section-title">备注</h4>
      <p v-if="record.remark" class="muted">{{ record.remark }}</p>
    </template>
  </el-drawer>
</template>

<style scoped>
.detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--ml-gap-3);
  padding-bottom: var(--ml-gap-3);
  border-bottom: 1px solid var(--ml-line);
}
.detail-head h3 { margin: 0; font-size: var(--ml-fs-lg); font-weight: 500; }
.detail-head p { margin: 4px 0 0; }
</style>
