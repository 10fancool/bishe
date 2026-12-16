<script setup>
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateText, dateTimeText } from '@ml/shared'

defineProps({
  drafts: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  failed: { type: String, default: '' },
  busyId: { type: Number, default: null }
})
const emit = defineEmits(['retry', 'resume', 'submit', 'discard'])
</script>

<template>
  <section id="exam-drafts" class="panel">
    <div class="panel-head">
      <h2>我的草稿</h2>
    </div>
    <StateBlock v-if="loading" state="loading" />
    <StateBlock v-else-if="failed" state="error" :desc="failed">
      <el-button size="small" @click="emit('retry')">重试</el-button>
    </StateBlock>
    <StateBlock v-else-if="drafts.length === 0" title="没有未完成的草稿" />
    <el-table v-else :data="drafts" size="small">
      <el-table-column prop="recordNo" label="处方号" min-width="140" />
      <el-table-column label="会员" width="80">
        <template #default="{ row }"><span class="ml-num">{{ row.memberId }}</span></template>
      </el-table-column>
      <el-table-column label="验光日期" width="110">
        <template #default="{ row }"><span class="ml-num">{{ dateText(row.examDate) }}</span></template>
      </el-table-column>
      <el-table-column label="版本" width="70" align="center">
        <template #default="{ row }"><span class="ml-num">{{ row.version }}</span></template>
      </el-table-column>
      <el-table-column label="更新时间" width="150">
        <template #default="{ row }"><span class="ml-num">{{ dateTimeText(row.updateTime) }}</span></template>
      </el-table-column>
      <el-table-column label="操作" width="180">
        <template #default="{ row }">
          <el-button link size="small" @click="emit('resume', row)">继续编辑</el-button>
          <el-button link size="small" type="primary" :loading="busyId === row.id" @click="emit('submit', row)">提交</el-button>
          <el-button link size="small" type="danger" :loading="busyId === row.id" @click="emit('discard', row)">丢弃</el-button>
        </template>
      </el-table-column>
    </el-table>
  </section>
</template>
