<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import ConsoleShell from '@/components/ConsoleShell.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import StatTile from '@ml/ui/components/StatTile.vue'
import { api, hasAnyRole, session } from '@/session'

const PAGE_SIZE = 20
const LOG_SIZE = 10
const loading = ref(false)
const error = ref('')
const rows = ref([])
const total = ref(0)
const page = ref(1)
/** 全量数据仅用于统计磁贴（服务端分页后单页数据不足以算门店总量） */
const statsRows = ref([])
const overview = ref(null)
let seq = 0
const stores = ref([])
const storeId = ref(session.user?.storeId || null)
const filters = reactive({ keyword: '', status: '' })
const dialogVisible = ref(false)
const saving = ref(false)
const current = ref(null)
const form = reactive({ qty: 1, warnThreshold: 5 })
const canEdit = computed(() => hasAnyRole(['STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']))
const isHQ = computed(() => hasAnyRole(['HQ_OPS', 'SYS_ADMIN']))
const normalized = computed(() => rows.value.map((row) => {
  const available = Math.max(0, (row.qty || 0) - (row.locked || 0))
  const threshold = row.warnThreshold ?? 5
  return { ...row, available, threshold, state: available <= 0 ? 'OUT' : available <= threshold ? 'LOW' : 'IN_STOCK' }
}))
const statsBase = computed(() => statsRows.value.map((row) => {
  const available = Math.max(0, (row.qty || 0) - (row.locked || 0))
  const threshold = row.warnThreshold ?? 5
  return { ...row, available, threshold, state: available <= 0 ? 'OUT' : available <= threshold ? 'LOW' : 'IN_STOCK' }
}))
const stats = computed(() => overview.value || ({
  skuCount: statsBase.value.length,
  quantity: statsBase.value.reduce((sum, r) => sum + r.qty, 0),
  available: statsBase.value.reduce((sum, r) => sum + r.available, 0),
  lowStock: statsBase.value.filter((r) => r.state === 'LOW').length,
  outOfStock: statsBase.value.filter((r) => r.state === 'OUT').length,
  locked: statsBase.value.reduce((sum, r) => sum + (r.locked || 0), 0)
}))
const stateMeta = { IN_STOCK: { label: '库存充足', type: 'success' }, LOW: { label: '库存紧张', type: 'warning' }, OUT: { label: '缺货', type: 'danger' } }
const logTypeMeta = {
  LOCK: { label: '锁定', type: 'info' },
  RELEASE: { label: '释放', type: 'info' },
  CONFIRM: { label: '支付扣减', type: 'success' },
  UNCONFIRM: { label: '支付回滚', type: 'warning' },
  INBOUND: { label: '入库', type: 'success' },
  OUTBOUND: { label: '出库', type: 'danger' },
  TRANSFER_OUT: { label: '调出', type: 'warning' },
  TRANSFER_IN: { label: '调入', type: 'success' },
  STOCKTAKE: { label: '盘点', type: 'primary' }
}

async function load() {
  if (!storeId.value) { error.value = "暂无可查看库存的门店"; return }
  const id = ++seq
  loading.value = true
  error.value = ''
  try {
    // 销售岗无汇总接口权限，沿用本店明细统计。
    const params = {
      keyword: filters.keyword.trim() || undefined,
      state: filters.status || undefined
    }
    const [data, all] = await Promise.all([
      api.inventory.list(storeId.value, page.value, PAGE_SIZE, params),
      canEdit.value ? api.inventory.overview(storeId.value) : api.inventory.list(storeId.value)
    ])
    if (seq !== id) return
    overview.value = canEdit.value ? (all?.[0] || { skuCount: 0, quantity: 0, available: 0, locked: 0, legacyLocked: 0, lowStock: 0, outOfStock: 0 }) : null
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total ?? rows.value.length)
    statsRows.value = canEdit.value ? rows.value : (all || [])
  } catch (e) {
    if (id !== seq) return
    error.value = e.message
    rows.value = []
    overview.value = null
    statsRows.value = []
  } finally {
    if (id === seq) loading.value = false
  }
}

/** 筛选条件变化回到第一页（筛选在服务端执行，翻页后口径不变） */
function onFilterChange() {
  page.value = 1
  load()
}

/** 门店切换回到第一页再加载 */
function onStoreChange() {
  page.value = 1
  load()
}
function openEdit(row) {
  current.value = row
  Object.assign(form, { qty: 1, warnThreshold: row.threshold })
  dialogVisible.value = true
}
async function save() {
  if (!current.value || saving.value || !canEdit.value) return
  saving.value = true
  try {
    if (form.qty > 0) {
      await api.inventory.inbound({ skuId: current.value.skuId, storeId: storeId.value, qty: form.qty, skuName: current.value.skuName })
      // 预警阈值保存失败时，重试只提交阈值。
      form.qty = 0
    }
    if (form.warnThreshold !== current.value.threshold) {
      await api.inventory.setWarnThreshold(current.value.skuId, storeId.value, form.warnThreshold)
    }
    ElMessage.success('库存与预警设置已保存')
    dialogVisible.value = false
    await load()
    if (logsVisible.value) loadLogs()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409 || !e.code) await load()
  } finally { saving.value = false }
}

// ---------------------------------------------------------------- 出库 / 盘点 / 调拨

const outboundVisible = ref(false)
const outboundSaving = ref(false)
const outboundForm = reactive({ qty: 1, reason: '' })
const stocktakeVisible = ref(false)
const stocktakeSaving = ref(false)
const stocktakeForm = reactive({ actualQty: 0, reason: '' })
const transferVisible = ref(false)
const transferSaving = ref(false)
const transferForm = reactive({ fromStoreId: null, toStoreId: null, qty: 1, reason: '' })
const transferTargets = computed(() => stores.value.filter((s) => s.id !== transferForm.fromStoreId))

function handleRowCommand(command, row) {
  current.value = row
  if (command === 'edit') { openEdit(row); return }
  if (command === 'outbound') {
    Object.assign(outboundForm, { qty: 1, reason: '' })
    outboundVisible.value = true
    return
  }
  if (command === 'stocktake') {
    // 默认带出当前在库量，改动只是差额，减少手输错误
    Object.assign(stocktakeForm, { actualQty: row.qty ?? 0, reason: '' })
    stocktakeVisible.value = true
    return
  }
  if (command === 'transfer') {
    Object.assign(transferForm, { fromStoreId: row.storeId, toStoreId: null, qty: 1, reason: '' })
    transferVisible.value = true
  }
}

async function submitOutbound() {
  if (!canEdit.value || outboundSaving.value || !current.value) return
  if (!outboundForm.qty || outboundForm.qty < 1) { ElMessage.warning('出库数量必须大于 0'); return }
  if (!outboundForm.reason.trim()) { ElMessage.warning('请填写出库原因'); return }
  outboundSaving.value = true
  try {
    await api.inventory.outbound({
      skuId: current.value.skuId,
      storeId: current.value.storeId,
      qty: outboundForm.qty,
      reason: outboundForm.reason.trim()
    })
    ElMessage.success('已出库，流水可在“库存流水”查看')
    outboundVisible.value = false
    await load()
    if (logsVisible.value) loadLogs()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409 || !e.code) await load()
  } finally { outboundSaving.value = false }
}

async function submitStocktake() {
  if (!canEdit.value || stocktakeSaving.value || !current.value) return
  if (stocktakeForm.actualQty === null || stocktakeForm.actualQty < 0) { ElMessage.warning('盘点数量不能为负数'); return }
  if (stocktakeForm.actualQty < (current.value.locked || 0)) {
    ElMessage.warning(`盘点数量不能低于当前锁定量 ${current.value.locked}`)
    return
  }
  if (!stocktakeForm.reason.trim()) { ElMessage.warning('请填写盘点原因'); return }
  stocktakeSaving.value = true
  try {
    await api.inventory.stocktake({
      skuId: current.value.skuId,
      storeId: current.value.storeId,
      actualQty: stocktakeForm.actualQty,
      reason: stocktakeForm.reason.trim()
    })
    ElMessage.success('盘点已保存，库存已按实数调整')
    stocktakeVisible.value = false
    await load()
    if (logsVisible.value) loadLogs()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409 || !e.code) await load()
  } finally { stocktakeSaving.value = false }
}

async function submitTransfer() {
  if (!isHQ.value || transferSaving.value || !current.value) return
  if (!transferForm.toStoreId) { ElMessage.warning('请选择调入门店'); return }
  if (transferForm.toStoreId === transferForm.fromStoreId) { ElMessage.warning('调入门店不能与调出门店相同'); return }
  if (!transferForm.qty || transferForm.qty < 1) { ElMessage.warning('调拨数量必须大于 0'); return }
  if (!transferForm.reason.trim()) { ElMessage.warning('请填写调拨原因'); return }
  transferSaving.value = true
  try {
    await api.inventory.transfer({
      skuId: current.value.skuId,
      fromStoreId: transferForm.fromStoreId,
      toStoreId: transferForm.toStoreId,
      qty: transferForm.qty,
      reason: transferForm.reason.trim()
    })
    ElMessage.success('调拨完成，两边库存与流水已同步')
    transferVisible.value = false
    await load()
    if (logsVisible.value) loadLogs()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409 || !e.code) await load()
  } finally { transferSaving.value = false }
}

// ---------------------------------------------------------------- 库存流水

const logsVisible = ref(false)
const logsLoading = ref(false)
const logsError = ref('')
const logRows = ref([])
const logTotal = ref(0)
const logPage = ref(1)
const logFilters = reactive({ bizType: '', bizNo: '', skuId: null })

async function loadLogs() {
  logsLoading.value = true
  logsError.value = ''
  try {
    const data = await api.inventory.logs(logFilters.bizNo.trim() || undefined, logPage.value, LOG_SIZE, {
      bizType: logFilters.bizType || undefined,
      skuId: logFilters.skuId ?? undefined
    })
    if (canEdit.value) statsRows.value = await api.inventory.list(storeId.value) || []
    logRows.value = Array.isArray(data) ? data : data?.list || []
    logTotal.value = Number(data?.total ?? logRows.value.length)
  } catch (e) {
    logsError.value = e.message
    logRows.value = []
  } finally {
    logsLoading.value = false
  }
}

function openLogs(row) {
  logsVisible.value = true
  logPage.value = 1
  logFilters.bizNo = ''
  logFilters.bizType = ''
  logFilters.skuId = row?.skuId ?? null
  loadLogs()
}

function clearSkuFilter() {
  logFilters.skuId = null
  logPage.value = 1
  loadLogs()
}

function onLogFilterChange() {
  logPage.value = 1
  loadLogs()
}

/** 流水的商品名：优先用当前页缓存，避免再请求一次详情 */
function skuNameOf(skuId) {
  return statsRows.value.find((item) => item.skuId === skuId)?.skuName || `SKU ${skuId}`
}

function fmtTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

function signedChange(type, value) {
  const n = Number(value ?? 0)
  if (type === 'STOCKTAKE') return n > 0 ? `+${n}` : String(n)
  return `${n}`
}

onMounted(async () => {
  if (isHQ.value) {
    try {
      stores.value = await api.store.list() || []
      storeId.value = storeId.value || stores.value[0]?.id
    } catch (e) { error.value = e.message }
  }
  await load()
})
</script>

<template>
  <ConsoleShell title="库存管理">
    <div class="ml-page">
      <div v-if="!error" class="tiles">
        <StatTile :value="stats.skuCount" label="库存 SKU" />
        <StatTile :value="stats.lowStock" label="库存紧张" tone="warning" />
        <StatTile :value="stats.outOfStock" label="缺货 SKU" tone="danger" />
        <StatTile :value="stats.quantity" label="在库总量" />
        <StatTile :value="stats.locked" label="锁定数量" />
        <StatTile :value="stats.available" label="可用数量" />
        <StatTile v-if="canEdit" :value="stats.legacyLocked ?? 0" label="其中历史待核对" />
      </div>

      <p class="field-help">全店可用量 = 在库总量 − 锁定数量。历史待核对量已包含在锁定数量中，无需再次扣减。{{ canEdit ? "" : "历史明细请联系店长核对。" }}</p>
      <section class="panel">
        <div class="panel-body">
          <div class="filters">
            <el-select v-if="isHQ" v-model="storeId" placeholder="选择门店" style="width: 200px" @change="onStoreChange"><el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" /></el-select>
            <el-input v-model="filters.keyword" clearable placeholder="搜索商品名称或 SKU 编号" style="width: 240px" @keyup.enter="onFilterChange" @clear="onFilterChange" />
            <el-select v-model="filters.status" clearable placeholder="全部状态" style="width: 140px" @change="onFilterChange"><el-option label="库存充足" value="IN_STOCK" /><el-option label="库存紧张" value="LOW" /><el-option label="缺货" value="OUT" /></el-select>
            <el-button :loading="loading" @click="onFilterChange">查询</el-button>
            <el-button text @click="openLogs(null)">库存流水</el-button>
          </div>
        </div>

        <StateBlock v-if="loading" state="loading" />
        <StateBlock v-else-if="error" state="error" :desc="error">
          <el-button size="small" @click="load">重试</el-button>
        </StateBlock>
        <StateBlock v-else-if="!normalized.length" title="没有匹配的库存记录" desc="调整搜索条件，或由店长完成首次入库" />

        <template v-else>
          <el-table :data="normalized">
          <el-table-column label="商品 / SKU" min-width="280"><template #default="{ row }"><div class="sku-name">{{ row.skuName || `SKU ${row.skuId}` }}</div><div class="sku-id">SKU <span class="ml-num">{{ row.skuId }}</span></div></template></el-table-column>
          <el-table-column label="在库" width="90" align="right"><template #default="{ row }"><span class="ml-num">{{ row.qty }}</span></template></el-table-column>
          <el-table-column label="锁定" width="90" align="right"><template #default="{ row }"><span class="ml-num">{{ row.locked }}</span></template></el-table-column>
          <el-table-column label="其中历史待核对" width="142" align="right"><template #default="{ row }"><span class="ml-num">{{ row.legacyLocked ?? "—" }}</span></template></el-table-column>
          <el-table-column label="可用" width="100" align="right"><template #default="{ row }"><strong class="available ml-num">{{ row.available }}</strong></template></el-table-column>
          <el-table-column label="预警阈值" width="110" align="right"><template #default="{ row }"><span class="ml-num">{{ row.threshold }}</span></template></el-table-column>
          <el-table-column label="状态" width="120"><template #default="{ row }"><el-tag :type="stateMeta[row.state].type" effect="light">{{ stateMeta[row.state].label }}</el-tag></template></el-table-column>
          <el-table-column label="操作" width="130" fixed="right">
            <template #default="{ row }">
              <el-button v-if="canEdit" type="primary" link @click="openEdit(row)">入库</el-button>
              <el-dropdown v-if="canEdit" trigger="click" @command="(command) => handleRowCommand(command, row)">
                <el-button type="primary" link>更多</el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="edit">入库 / 预警</el-dropdown-item>
                    <el-dropdown-item command="outbound">出库</el-dropdown-item>
                    <el-dropdown-item command="stocktake">盘点</el-dropdown-item>
                    <el-dropdown-item v-if="isHQ" command="transfer" divided>调拨到其他门店</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
              <el-button type="primary" link @click="openLogs(row)">流水</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="panel-foot">
          <el-pagination
            v-model:current-page="page"
            layout="prev, pager, next, total"
            :page-size="PAGE_SIZE"
            :total="total"
            size="small"
            @current-change="load"
          />
        </div>
        </template>
      </section>
    </div>

    <el-dialog v-model="dialogVisible" title="入库与库存预警" width="460px">
      <div v-if="current" class="edit-product">{{ current.skuName }}<span>当前可用 <span class="ml-num">{{ current.available }}</span> · 锁定 <span class="ml-num">{{ current.locked }}</span></span></div>
      <el-form label-position="top">
        <el-form-item label="本次入库数量"><el-input-number v-model="form.qty" :min="0" :max="100000" style="width: 100%" /><p class="field-help">填 0 则仅修改预警阈值。</p></el-form-item>
        <el-form-item label="库存紧张预警阈值"><el-input-number v-model="form.warnThreshold" :min="0" :max="100000" style="width: 100%" /><p class="field-help">可用 ≤ 阈值 → 库存紧张；可用为 0 → 缺货。</p></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialogVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>

    <el-dialog v-model="outboundVisible" title="库存出库" width="460px">
      <div v-if="current" class="edit-product">{{ current.skuName }}<span>当前可用 <span class="ml-num">{{ current.available }}</span> · 锁定 <span class="ml-num">{{ current.locked }}</span></span></div>
      <el-form label-position="top">
        <el-form-item label="出库数量">
          <el-input-number v-model="outboundForm.qty" :min="1" :max="current?.available || 1" style="width: 100%" />
          <p class="field-help">出库不能超过当前可用量，已锁定的订单库存不会被占用。</p>
        </el-form-item>
        <el-form-item label="出库原因">
          <el-input v-model="outboundForm.reason" maxlength="100" show-word-limit placeholder="如：演示镜架损耗、活动赠品、内部领用" />
          <p class="field-help">原因和操作人会写进库存流水，事后可追。</p>
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="outboundVisible = false">取消</el-button><el-button type="primary" :loading="outboundSaving" @click="submitOutbound">确认出库</el-button></template>
    </el-dialog>

    <el-dialog v-model="stocktakeVisible" title="库存盘点" width="460px">
      <div v-if="current" class="edit-product">{{ current.skuName }}<span>账面在库 <span class="ml-num">{{ current.qty }}</span> · 锁定 <span class="ml-num">{{ current.locked }}</span> · 可用 <span class="ml-num">{{ current.available }}</span></span></div>
      <el-form label-position="top">
        <el-form-item label="盘点实数（在库数量）">
          <el-input-number v-model="stocktakeForm.actualQty" :min="0" :max="100000" style="width: 100%" />
          <p class="field-help">保存后直接把在库量改为该数字；不能低于锁定量 {{ current?.locked ?? 0 }}。</p>
        </el-form-item>
        <el-form-item label="盘点原因">
          <el-input v-model="stocktakeForm.reason" maxlength="100" show-word-limit placeholder="如：月末盘点盘亏 2 件、到货补录" />
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="stocktakeVisible = false">取消</el-button><el-button type="primary" :loading="stocktakeSaving" @click="submitStocktake">保存盘点</el-button></template>
    </el-dialog>

    <el-dialog v-model="transferVisible" title="门店间调拨" width="480px">
      <div v-if="current" class="edit-product">{{ current.skuName }}<span>调出门店可用 <span class="ml-num">{{ current.available }}</span></span></div>
      <el-form label-position="top">
        <el-form-item label="调入门店">
          <el-select v-model="transferForm.toStoreId" placeholder="选择调入门店" style="width: 100%">
            <el-option v-for="s in transferTargets" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="调拨数量">
          <el-input-number v-model="transferForm.qty" :min="1" :max="current?.available || 1" style="width: 100%" />
        </el-form-item>
        <el-form-item label="调拨原因">
          <el-input v-model="transferForm.reason" maxlength="100" show-word-limit placeholder="如：门店间补货、调拨支援演示" />
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="transferVisible = false">取消</el-button><el-button type="primary" :loading="transferSaving" @click="submitTransfer">确认调拨</el-button></template>
    </el-dialog>

    <el-drawer v-model="logsVisible" title="库存流水" size="760px">
      <div class="log-filters">
        <el-select v-model="logFilters.bizType" clearable placeholder="全部类型" style="width: 150px" @change="onLogFilterChange">
          <el-option v-for="(meta, key) in logTypeMeta" :key="key" :label="meta.label" :value="key" />
        </el-select>
        <el-input v-model="logFilters.bizNo" clearable placeholder="按单号精确查询" style="width: 220px" @keyup.enter="onLogFilterChange" @clear="onLogFilterChange" />
        <el-button :loading="logsLoading" @click="onLogFilterChange">查询</el-button>
        <el-tag v-if="logFilters.skuId" closable type="info" @close="clearSkuFilter">仅看 SKU {{ logFilters.skuId }}</el-tag>
      </div>

      <StateBlock v-if="logsLoading" state="loading" />
      <StateBlock v-else-if="logsError" state="error" :desc="logsError"><el-button size="small" @click="loadLogs">重试</el-button></StateBlock>
      <StateBlock v-else-if="!logRows.length" state="empty" title="暂无库存流水" desc="入库、出库、调拨、盘点和订单占用都会记录在这里" />

      <template v-else>
        <el-table :data="logRows" size="small">
          <el-table-column label="时间" width="140"><template #default="{ row }">{{ fmtTime(row.createTime) }}</template></el-table-column>
          <el-table-column label="类型" width="96"><template #default="{ row }"><el-tag size="small" :type="logTypeMeta[row.bizType]?.type || 'info'" effect="light">{{ logTypeMeta[row.bizType]?.label || row.bizType }}</el-tag></template></el-table-column>
          <el-table-column label="商品" min-width="180"><template #default="{ row }"><div>{{ skuNameOf(row.skuId) }}</div><div class="sku-id">SKU {{ row.skuId }} · 门店 {{ row.storeId }}</div></template></el-table-column>
          <el-table-column label="变更" width="80" align="right"><template #default="{ row }"><span class="ml-num">{{ signedChange(row.bizType, row.changeQty) }}</span></template></el-table-column>
          <el-table-column label="可用量前 → 后" width="120" align="right"><template #default="{ row }"><span class="ml-num">{{ row.beforeQty }} → {{ row.afterQty }}</span></template></el-table-column>
          <el-table-column label="操作人" width="100"><template #default="{ row }">{{ row.operatorName || '—' }}</template></el-table-column>
          <el-table-column label="原因 / 单号" min-width="160"><template #default="{ row }"><div>{{ row.remark || '—' }}</div><div class="sku-id">{{ row.bizNo || '' }}</div></template></el-table-column>
        </el-table>
        <div class="panel-foot">
          <el-pagination v-model:current-page="logPage" layout="prev, pager, next, total" :page-size="LOG_SIZE" :total="logTotal" size="small" @current-change="loadLogs" />
        </div>
      </template>
    </el-drawer>
  </ConsoleShell>
</template>

<style scoped>
.sku-name { color: var(--ml-ink); font-weight: 500; }
.sku-id { margin-top: 4px; color: var(--ml-ink-3); font-size: 12px; }
.available { font-size: 16px; }
.edit-product { margin-bottom: 20px; padding: 12px; border-radius: 10px; background: var(--ml-surface-2); font-weight: 500; }
.edit-product span { display: block; margin-top: 5px; color: var(--ml-ink-3); font-size: 12px; font-weight: 400; }
.field-help { margin: 7px 0 0; color: var(--ml-ink-3); font-size: 12px; line-height: 1.6; }
.log-filters { display: flex; gap: 10px; margin-bottom: 14px; }
</style>
