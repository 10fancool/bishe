<script setup>
/**
 * 排班号源（管理端，运营视角，只读统计）：总部看任意门店或全部。
 * 店铺端有同款视图（本店口径）；批量生成在门店管理抽屉（原位置）。
 */
import { computed, onMounted, ref } from 'vue'
import SlotBoard from '@ml/ui/components/SlotBoard.vue'
import { todayText } from '@ml/shared'
import { api } from '@/session'

const loading = ref(false)
const failed = ref('')
const summary = ref(null)
const stores = ref([])
const storeId = ref(null)
const range = ref([todayText(), todayText(6)])
const optometristId = ref(null)

async function load() {
  if (!range.value || !range.value.length) return
  loading.value = true
  failed.value = ''
  try {
    summary.value = await api.store.slotsSummary({
      dateFrom: range.value[0],
      dateTo: range.value[1],
      storeId: storeId.value || undefined,
      optometristId: optometristId.value || undefined
    })
  } catch (e) {
    failed.value = e.message
    summary.value = null
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    stores.value = (await api.store.list()) || []
  } catch {
    stores.value = []
  }
  await load()
})

const optometrists = computed(() => summary.value?.optometrists || [])
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-select v-model="storeId" clearable placeholder="全部门店" style="width: 180px" @change="load">
          <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
        </el-select>
        <el-date-picker
          v-model="range"
          type="daterange"
          value-format="YYYY-MM-DD"
          :clearable="false"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          @change="load"
        />
        <el-select v-model="optometristId" clearable placeholder="全部验光师" style="width: 150px" @change="load">
          <el-option v-for="o in optometrists" :key="o.optometristId" :label="o.name" :value="o.optometristId" />
        </el-select>
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>
    <SlotBoard :summary="summary" :loading="loading" :failed="failed" @retry="load" />
  </div>
</template>
