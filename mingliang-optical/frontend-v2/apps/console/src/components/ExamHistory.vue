<script setup>
import StateBlock from '@ml/ui/components/StateBlock.vue'
import RxTrendChart from '@ml/ui/components/RxTrendChart.vue'
import { dateText, examTypeLabel, formStatus, reviewStatus, riskLevel } from '@ml/shared'
import { elTagType } from '@/utils'

defineProps({ history: Array, historyLoading: Boolean, historyFailed: String, historyTotal: Number, pageSize: Number })
const historyPage = defineModel('page', { type: Number, required: true })
const trendEye = defineModel('eye', { type: String, required: true })
const emit = defineEmits(['retry', 'page', 'view'])
</script>

<template>
  <section class="panel">
    <div class="panel-head">
      <h2>会员历史处方</h2>
    </div>

    <StateBlock v-if="historyLoading" state="loading" />
    <StateBlock v-else-if="historyFailed" state="error" :desc="historyFailed">
      <el-button size="small" @click="emit('retry')">重试</el-button>
    </StateBlock>
    <StateBlock v-else-if="history.length === 0" title="该会员还没有已提交的处方" />

    <el-table v-else :data="history" size="small">
      <el-table-column prop="recordNo" label="处方号" min-width="140" />
      <el-table-column label="验光日期" width="110">
        <template #default="{ row }"><span class="ml-num">{{ dateText(row.examDate) }}</span></template>
      </el-table-column>
      <el-table-column label="验光方式" width="110">
        <template #default="{ row }">{{ examTypeLabel(row.examType) }}</template>
      </el-table-column>
      <el-table-column label="风险" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="elTagType(riskLevel(row.riskLevel).tone)">
            {{ riskLevel(row.riskLevel).label }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="复核" width="100">
        <template #default="{ row }">{{ reviewStatus(row.reviewStatus) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">{{ row.superseded ? "已更正" : row.supersedesId ? "更正版" : formStatus(row.formStatus) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="90">
        <template #default="{ row }">
          <el-button link size="small" @click="emit('view', row)">查看</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="panel-foot">
      <el-pagination
        v-model:current-page="historyPage"
        layout="prev, pager, next, total"
        :page-size="pageSize"
        :total="historyTotal"
        size="small"
        @current-change="emit('page', $event)"
      />
    </div>
    <div v-if="!historyLoading && !historyFailed && history.length" class="panel-body trend-section">
      <div class="trend-header">
        <h3>等效球镜趋势 · 本页记录</h3>
        <el-radio-group v-model="trendEye" size="small" aria-label="选择眼别">
          <el-radio-button value="od">右眼 OD</el-radio-button>
          <el-radio-button value="os">左眼 OS</el-radio-button>
        </el-radio-group>
      </div>
      <RxTrendChart :records="history" :eye="trendEye" :show-reminder="historyPage === 1" />
    </div>
  </section>

  <!-- 验光单 -->
</template>

<style scoped>
.trend-section { padding: var(--ml-gap-4); }
</style>
