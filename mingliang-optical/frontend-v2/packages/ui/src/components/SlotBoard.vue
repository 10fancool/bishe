<script setup>
/**
 * 号源统计视图（只读，店铺端/管理端共用）：
 * 总量磁贴 → 验光师汇总表 → 按日期分组的时段明细（可展开）。
 * 数据来自 /store/slots/summary（SlotSummaryVO），布局自解释、不写多余说明。
 */
import { ref, watch } from 'vue'
import StateBlock from './StateBlock.vue'
import StatTile from './StatTile.vue'

const props = defineProps({
  summary: { type: Object, default: null },
  loading: { type: Boolean, default: false },
  failed: { type: String, default: '' }
})
defineEmits(['retry'])

const openDays = ref([])
watch(() => props.summary?.days, (days) => {
  openDays.value = days?.length ? [days[0].date] : []
})

const num = (value) => Number(value ?? 0)
</script>

<template>
  <StateBlock v-if="loading" state="loading" />
  <StateBlock v-else-if="failed" state="error" :desc="failed">
    <el-button size="small" @click="$emit('retry')">重试</el-button>
  </StateBlock>

  <template v-else-if="summary && (summary.days?.length || summary.optometrists?.length)">
    <div class="tiles">
      <StatTile :value="num(summary.totalCapacity)" label="总号" />
      <StatTile :value="num(summary.totalBooked)" label="已约" tone="warning" />
      <StatTile :value="num(summary.totalAvailable)" label="剩余" />
    </div>

    <section class="panel">
      <h3 class="panel-title">验光师</h3>
      <el-table :data="summary.optometrists" size="small">
        <el-table-column prop="name" label="验光师" min-width="140" />
        <el-table-column label="号源" width="90" align="right">
          <template #default="{ row }"><span class="ml-num">{{ row.slotCount }}</span></template>
        </el-table-column>
        <el-table-column label="总号" width="90" align="right">
          <template #default="{ row }"><span class="ml-num">{{ row.capacity }}</span></template>
        </el-table-column>
        <el-table-column label="已约" width="90" align="right">
          <template #default="{ row }"><span class="ml-num">{{ row.booked }}</span></template>
        </el-table-column>
        <el-table-column label="剩余" width="90" align="right">
          <template #default="{ row }"><strong class="ml-num">{{ row.available }}</strong></template>
        </el-table-column>
      </el-table>
    </section>

    <section class="panel">
      <h3 class="panel-title">按日期</h3>
      <el-collapse v-model="openDays">
        <el-collapse-item v-for="day in summary.days" :key="day.date" :name="day.date">
          <template #title>
            <div class="day-head">
              <strong class="ml-num">{{ day.date }}</strong>
              <span class="day-nums ml-num">总号 {{ day.capacity }} · 已约 {{ day.booked }} · 剩余 {{ day.available }}</span>
            </div>
          </template>
          <el-table :data="day.slots" size="small">
            <el-table-column label="时段" min-width="110">
              <template #default="{ row }"><span class="ml-num">{{ row.startTime }}–{{ row.endTime }}</span></template>
            </el-table-column>
            <el-table-column prop="optometristName" label="验光师" min-width="110" />
            <el-table-column v-if="!summary.storeId" prop="storeName" label="门店" min-width="130" />
            <el-table-column label="总号" width="80" align="right">
              <template #default="{ row }"><span class="ml-num">{{ row.capacity }}</span></template>
            </el-table-column>
            <el-table-column label="已约" width="80" align="right">
              <template #default="{ row }"><span class="ml-num">{{ row.booked }}</span></template>
            </el-table-column>
            <el-table-column label="剩余" width="80" align="right">
              <template #default="{ row }"><strong class="ml-num">{{ row.available }}</strong></template>
            </el-table-column>
          </el-table>
        </el-collapse-item>
      </el-collapse>
    </section>
  </template>

  <StateBlock v-else state="empty" title="该范围内暂无号源" desc="在门店管理中批量生成后，这里会按日期与验光师汇总" />
</template>

<style scoped>
.tiles {
  display: grid;
  grid-template-columns: repeat(3, minmax(140px, 220px));
  gap: var(--ml-gap-3);
  margin-bottom: var(--ml-gap-4);
}
.panel {
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  box-shadow: var(--ml-shadow-1);
  padding: var(--ml-gap-4) var(--ml-gap-5);
  margin-bottom: var(--ml-gap-4);
}
.panel-title {
  margin: 0 0 var(--ml-gap-3);
  font-size: 15px;
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}
.day-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-3);
  width: 100%;
  padding-right: var(--ml-gap-3);
}
.day-nums {
  color: var(--ml-ink-3);
  font-size: 12px;
}
:deep(.el-collapse) {
  border-top: none;
  border-bottom: none;
}
:deep(.el-collapse-item__header) {
  height: 44px;
  border-bottom: 1px solid var(--ml-line);
  font-size: 13px;
}
:deep(.el-collapse-item__wrap) {
  border-bottom: 1px solid var(--ml-line);
}
</style>
