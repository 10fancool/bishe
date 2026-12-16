<script setup>
/**
 * 号源管理（店铺端）：统计看板 + 批量放号 + 号源明细删除。
 * 店长只能在门店工作台完成排班，不用再登录管理端。
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import ConsoleShell from '@/components/ConsoleShell.vue'
import SlotBoard from '@ml/ui/components/SlotBoard.vue'
import { todayText } from '@ml/shared'
import { api, session } from '@/session'

const loading = ref(false)
const failed = ref('')
const summary = ref(null)
const range = ref([todayText(), todayText(6)])
const optometristId = ref(null)
const storeId = ref(session.user?.storeId || null)

const stores = ref([])
const optometrists = ref([])

const batchVisible = ref(false)
const batchSaving = ref(false)
const copyingTemplate = ref(false)
const batchForm = reactive({
  optometristId: null,
  range: [todayText(1), todayText(7)],
  templates: [{ startTime: '09:00', endTime: '09:30', capacity: 1 }]
})

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailOptometristId = ref(null)
const detailDate = ref(todayText())
const detailSlots = ref([])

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

/** 门店与验光师名单：批量放号、明细删除都需要真实 id */
async function loadMeta() {
  try {
    stores.value = (await api.store.list()) || []
    if (!storeId.value) storeId.value = stores.value[0]?.id || null
    optometrists.value = storeId.value
      ? (await api.store.optometrists(storeId.value)) || []
      : []
  } catch (e) {
    ElMessage.error(e.message)
    stores.value = []
    optometrists.value = []
  }
}

async function onStoreChange() {
  optometristId.value = null
  await loadMeta()
  await load()
}

onMounted(async () => {
  await loadMeta()
  await load()
})

const optometristOptions = computed(() =>
  optometrists.value.length ? optometrists.value : summary.value?.optometrists || []
)

function openBatch() {
  batchForm.optometristId = optometristId.value || optometrists.value[0]?.id || null
  batchForm.range = [todayText(1), todayText(7)]
  batchForm.templates = [{ startTime: '09:00', endTime: '09:30', capacity: 1 }]
  batchVisible.value = true
}

function addTemplate() {
  batchForm.templates.push({ startTime: '10:00', endTime: '10:30', capacity: 1 })
}

async function copyTemplate() {
  const doctor = batchForm.optometristId
  const store = storeId.value
  copyingTemplate.value = true
  try {
    const rows = await api.store.recentSlotTemplate(store, doctor)
    if (!batchVisible.value || doctor !== batchForm.optometristId || store !== storeId.value) return
    if (!rows.length) return ElMessage.info('该验光师暂无历史排班模板')
    batchForm.templates = rows.map(row => ({ ...row, startTime: row.startTime.slice(0, 5), endTime: row.endTime.slice(0, 5) }))
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    copyingTemplate.value = false
  }
}

function removeTemplate(index) {
  if (batchForm.templates.length <= 1) return
  batchForm.templates.splice(index, 1)
}

async function submitBatch() {
  if (batchSaving.value) return
  if (!storeId.value) {
    ElMessage.warning('请先选择门店')
    return
  }
  if (!batchForm.optometristId) {
    ElMessage.warning('请选择验光师')
    return
  }
  const [from, to] = batchForm.range || []
  if (!from || !to) {
    ElMessage.warning('请选择日期区间')
    return
  }
  batchSaving.value = true
  try {
    const result = await api.store.slotBatch({
      storeId: storeId.value,
      optometristId: batchForm.optometristId,
      dateFrom: from,
      dateTo: to,
      templates: batchForm.templates.map((t) => ({
        startTime: t.startTime,
        endTime: t.endTime,
        capacity: Number(t.capacity) || 1
      }))
    })
    ElMessage.success(
      `已生成 ${result?.created ?? 0} 个号源，跳过 ${result?.skipped ?? 0} 个重复时段`
    )
    batchVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    batchSaving.value = false
  }
}

function openDetail(optometrist) {
  detailOptometristId.value =
    (optometrist && optometrist.optometristId) ||
    optometristId.value ||
    optometrists.value[0]?.id ||
    null
  detailDate.value = todayText()
  detailVisible.value = true
  loadDetail()
}

async function loadDetail() {
  if (!detailOptometristId.value) return
  detailLoading.value = true
  try {
    detailSlots.value =
      (await api.store.slots(detailOptometristId.value, detailDate.value)) || []
  } catch (e) {
    ElMessage.error(e.message)
    detailSlots.value = []
  } finally {
    detailLoading.value = false
  }
}

async function removeSlot(slot) {
  if (slot.booked > 0) return
  try {
    await ElMessageBox.confirm(
      `删除 ${slot.workDate} ${slot.startTime} - ${slot.endTime} 的号源？`,
      '删除号源',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await api.store.slotDelete(slot.id)
    ElMessage.success('号源已删除')
    await Promise.all([loadDetail(), load()])
  } catch (e) {
    ElMessage.error(e.message)
  }
}
</script>

<template>
  <ConsoleShell title="号源管理">
    <template #actions>
      <el-select
        v-if="stores.length > 1"
        v-model="storeId"
        placeholder="选择门店"
        style="width: 150px"
        @change="onStoreChange"
      >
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
        <el-option
          v-for="o in optometristOptions"
          :key="o.optometristId || o.id"
          :label="o.name"
          :value="o.optometristId || o.id"
        />
      </el-select>
      <el-button type="primary" plain @click="openBatch">批量放号</el-button>
      <el-button @click="openDetail()">号源明细</el-button>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </template>
    <SlotBoard :summary="summary" :loading="loading" :failed="failed" @retry="load" />

    <el-dialog v-model="batchVisible" title="批量生成号源" width="600px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="验光师" required>
          <el-select v-model="batchForm.optometristId" placeholder="选择验光师" style="width: 100%">
            <el-option v-for="o in optometrists" :key="o.id" :label="o.name" :value="o.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期区间" required>
          <el-date-picker
            v-model="batchForm.range"
            type="daterange"
            value-format="YYYY-MM-DD"
            :clearable="false"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
          />
        </el-form-item>
        <el-form-item label="时段模板" required>
          <el-button link type="primary" :loading="copyingTemplate" :disabled="!batchForm.optometristId"
            @click="copyTemplate">沿用最近排班</el-button>
          <div class="tpl-list">
            <div v-for="(t, idx) in batchForm.templates" :key="idx" class="tpl">
              <el-time-picker
                v-model="t.startTime"
                format="HH:mm"
                value-format="HH:mm"
                placeholder="开始"
                style="width: 110px"
              />
              <span>—</span>
              <el-time-picker
                v-model="t.endTime"
                format="HH:mm"
                value-format="HH:mm"
                placeholder="结束"
                style="width: 110px"
              />
              <el-input-number v-model="t.capacity" :min="1" :max="50" size="small" />
              <el-button
                link
                type="danger"
                :disabled="batchForm.templates.length === 1"
                @click="removeTemplate(idx)"
              >
                删除
              </el-button>
            </div>
            <el-button link type="primary" @click="addTemplate">+ 添加时段</el-button>
          </div>
        </el-form-item>
      </el-form>
      <p class="muted">重复时段会自动跳过，不会覆盖已有号源；一次最多生成 60 天。</p>
      <template #footer>
        <el-button @click="batchVisible = false">取消</el-button>
        <el-button type="primary" :loading="batchSaving" @click="submitBatch">确认生成</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="detailVisible" title="号源明细" width="640px" destroy-on-close>
      <div class="detail-tools">
        <el-select
          v-model="detailOptometristId"
          placeholder="选择验光师"
          style="width: 170px"
          @change="loadDetail"
        >
          <el-option
            v-for="o in optometristOptions"
            :key="o.optometristId || o.id"
            :label="o.name"
            :value="o.optometristId || o.id"
          />
        </el-select>
        <el-date-picker
          v-model="detailDate"
          type="date"
          value-format="YYYY-MM-DD"
          :clearable="false"
          @change="loadDetail"
        />
      </div>
      <el-table v-loading="detailLoading" :data="detailSlots" size="small" empty-text="当天没有号源">
        <el-table-column prop="startTime" label="开始" width="90" />
        <el-table-column prop="endTime" label="结束" width="90" />
        <el-table-column prop="capacity" label="容量" width="70" />
        <el-table-column prop="booked" label="已约" width="70" />
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button
              link
              :type="row.booked > 0 ? 'info' : 'danger'"
              size="small"
              :disabled="row.booked > 0"
              @click="removeSlot(row)"
            >
              {{ row.booked > 0 ? '已有预约' : '删除' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </ConsoleShell>
</template>

<style scoped>
.tpl-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.tpl {
  display: flex;
  align-items: center;
  gap: 8px;
}

.detail-tools {
  display: flex;
  gap: 10px;
  margin-bottom: 12px;
}

.muted {
  margin: 0;
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
}
</style>
