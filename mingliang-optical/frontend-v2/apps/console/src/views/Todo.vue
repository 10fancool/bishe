<script setup>
import { computed, reactive, ref, watch } from 'vue'
import StatTile from '@ml/ui/components/StatTile.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ConsoleShell from '@/components/ConsoleShell.vue'
import { dateText, money, orderStatus, orderStatusTone, roleNames, todayText } from '@ml/shared'
import { api, session } from '@/session'
import { canSeeNav } from '@/nav'
import { elTagType } from '@/utils'

const tilesData = reactive({})
const filterKey = `ml.console.todoRole.${session.user?.username}`
const roleFilter = ref(localStorage.getItem(filterKey) || 'all')
const loading = ref(true)
const failed = ref('')

const recent = ref([])
const recentLoading = ref(true)
const recentFailed = ref('')

const pageSize = { page: 1, size: 1 }
const pageCount = async (request) => Number((await request)?.total ?? 0)
const appointment = (key, label, status) => ({ key, label, path: '/appointments', query: { status },
  load: () => api.appointment.list({ ...pageSize, date: todayText(), status }), number: 'appointmentNo' })
const order = (status, label) => ({ key: status, label, path: '/orders', query: { status },
  load: () => api.order.page({ ...pageSize, status }), number: 'orderNo' })
const lab = (status, label) => ({ key: status, label, path: '/lab', query: { status },
  load: () => api.lab.list({ ...pageSize, status }), number: 'labNo' })
const appointments = appointment('appointments', '今日预约')
const checkin = appointment('checkin', '待签到', 'BOOKED')
const pickup = order('PENDING_PICKUP', '待取镜')
const jobTiles = {
  SALES: [
    appointments,
    checkin,
    { key: 'delegate', label: '代客下单', path: '/delegated-order' }, pickup
  ],
  OPTOMETRY: [
    { key: 'visits', label: '待验光顾客', path: '/optometry', query: { queue: 'visits' },
      load: () => api.appointment.readyForExam(pageSize), number: 'appointmentNo' },
    { key: 'drafts', label: '我的草稿', path: '/optometry', query: { queue: 'drafts' }, load: async () => (await api.optometry.myDrafts()).length },
    { key: 'history', label: '验光记录', path: '/optometry' }
  ],
  ORDER_AUDIT: [order('PENDING_AUDIT', '待审核订单'), order('AUDIT_OVERDUE', '审核超时订单')],
  LAB: [lab('WAITING', '待加工'), lab('WORKING', '加工中'), lab('REWORK', '返工任务')],
  QC: [lab('QUALITY', '待质检'), lab('REWORK', '质检异常'), lab('PACKING', '待包装')],
  STORE_MGR: [
    { key: 'revenue', label: '今日营收', load: async () => money((await api.report.summary({ dateFrom: todayText(), dateTo: todayText() })).total?.totalAmount) },
    checkin,
    { key: 'review', label: '待复核处方', path: '/review', load: () => api.optometry.pending(1, 1),
      number: 'recordNo', target: 'recordId', field: 'id' },
    { key: 'inventory', label: '库存预警', path: '/inventory', load: async () =>
      (await api.inventory.overview()).reduce((sum, row) => sum + Number(row.lowStock || 0) + Number(row.outOfStock || 0), 0) },
    { key: 'refunds', label: '退款审批', path: '/orders', query: { panel: 'refunds' }, load: () => pageCount(api.order.refundPage({ ...pageSize, status: 'PENDING' })) },
    lab('WAITING', '待加工'), lab('QUALITY', '待质检'), appointments, pickup, order('AUDIT_OVERDUE', '审核超时订单')
  ]
}
jobTiles.HQ_OPS = jobTiles.STORE_MGR
jobTiles.SYS_ADMIN = [...jobTiles.STORE_MGR, ...jobTiles.ORDER_AUDIT, ...jobTiles.LAB, ...jobTiles.QC]

const accountRoles = computed(() => (session.user?.roles || []).filter(role => jobTiles[role]))
const activeRole = computed(() => accountRoles.value.includes(roleFilter.value) ? roleFilter.value : 'all')
const roles = computed(() => activeRole.value === 'all' ? accountRoles.value : [activeRole.value])
watch(roleFilter, value => localStorage.setItem(filterKey, value))

const tiles = computed(() => [...new Map(roles.value.flatMap(role => jobTiles[role] || [])
  .filter(tile => !tile.path || canSeeNav(tile.path, session.user?.menus)).map(tile => [tile.key, tile])).values()])
const showRecent = computed(() => canSeeNav('/orders', session.user?.menus)
  && roles.value.some(role => ['SALES', 'STORE_MGR', 'ORDER_AUDIT', 'HQ_OPS', 'SYS_ADMIN'].includes(role)))

let loadSequence = 0
async function load() {
  const sequence = ++loadSequence
  loading.value = true
  failed.value = ''
  const requests = tiles.value.filter(tile => tile.load)
  const results = await Promise.allSettled(requests.map(tile => tile.load()))
  if (sequence !== loadSequence) return
  results.forEach((result, index) => { tilesData[requests[index].key] = result.status === 'fulfilled' ? result.value : '—' })
  failed.value = results.some(result => result.status === 'rejected') ? '部分待办暂时无法加载' : ''
  loading.value = false
}

function recordLink(tile, record) {
  return { path: tile.path, query: { [tile.target || tile.number]: record[tile.field || tile.number] } }
}

async function loadRecent() {
  recentLoading.value = true
  recentFailed.value = ''
  try {
    const page = await api.order.page({ page: 1, size: 6 })
    recent.value = page?.list || []
  } catch (e) {
    recentFailed.value = e.message
  } finally {
    recentLoading.value = false
  }
}

function refresh() {
  load()
  if (showRecent.value) loadRecent()
}

watch(roles, refresh, { immediate: true })
</script>

<template>
  <ConsoleShell title="今日待办">
    <template #actions>
      <label v-if="accountRoles.length > 1" class="task-filter">
        <span>待办筛选</span>
        <el-select :model-value="activeRole" aria-label="待办筛选" style="width: 130px"
          @update:model-value="roleFilter = $event">
          <el-option label="全部待办" value="all" />
          <el-option v-for="role in accountRoles" :key="role" :label="roleNames([role])" :value="role" />
        </el-select>
      </label>
      <el-button :loading="loading || (showRecent && recentLoading)" @click="refresh">刷新</el-button>
    </template>

    <div class="ml-page">
      <StateBlock v-if="loading" state="loading" class="panel-box" />
      <template v-else>
        <el-alert v-if="failed" :title="failed" type="warning" :closable="false" />
        <div class="tiles">
          <div v-for="tile in tiles" :key="tile.key" class="task-tile">
            <StatTile :label="tile.label" :value="tile.load ? (tilesData[tile.key]?.total ?? tilesData[tile.key] ?? '—') : '打开'"
              :to="tile.path ? { path: tile.path, query: tile.query } : undefined" />
            <RouterLink v-if="tile.number && tilesData[tile.key]?.list?.[0]?.[tile.number]"
              :to="recordLink(tile, tilesData[tile.key].list[0])" class="record-link"
              :aria-label="`打开${tile.label} ${tilesData[tile.key].list[0][tile.number]}`">
              <span class="ml-num">{{ tilesData[tile.key].list[0][tile.number] }}</span>
              <span aria-hidden="true">打开 →</span>
            </RouterLink>
          </div>
        </div>

        <div v-if="!tiles.length" class="panel panel-box">
          <StateBlock
            title="今天没有待处理事项"
            desc="新的预约与加工工单会出现在这里"
          />
        </div>
      </template>

      <section v-if="showRecent" class="panel">
        <div class="panel-head">
          <h2>最近订单</h2>
          <RouterLink to="/orders" class="more">查看全部</RouterLink>
        </div>

        <StateBlock v-if="recentLoading" state="loading" />
        <StateBlock v-else-if="recentFailed" state="error" :desc="recentFailed">
          <el-button size="small" @click="loadRecent">重试</el-button>
        </StateBlock>
        <StateBlock v-else-if="recent.length === 0" title="今天还没有订单" />
        <el-table v-else :data="recent" size="small">
          <el-table-column label="订单号" min-width="150">
            <template #default="{ row }">
              <RouterLink :to="{ path: '/orders', query: { orderNo: row.orderNo } }" class="more ml-num">{{ row.orderNo }}</RouterLink>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="elTagType(orderStatusTone(row.status))">
                {{ orderStatus(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="金额" width="110" align="right">
            <template #default="{ row }"><span class="ml-num">{{ money(row.totalAmount) }}</span></template>
          </el-table-column>
          <el-table-column label="创建" width="110">
            <template #default="{ row }"><span class="ml-num">{{ dateText(row.createTime) }}</span></template>
          </el-table-column>
        </el-table>
      </section>
    </div>
  </ConsoleShell>
</template>

<style scoped>
.task-filter { display: flex; align-items: center; gap: 8px; font-size: var(--ml-fs-sm); }
.task-tile { min-width: 0; display: flex; flex-direction: column; }
.task-tile > :first-child { flex: 1; }
.record-link { display: flex; justify-content: space-between; flex-wrap: wrap; gap: 4px 8px; padding: 8px 12px;
  color: var(--ml-brand); font-size: var(--ml-fs-sm); text-decoration: none; }
.record-link:hover { text-decoration: underline; }
.panel-box {
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  background: var(--ml-surface);
}

.more {
  font-size: var(--ml-fs-sm);
  color: var(--ml-brand);
  text-decoration: none;
  transition: opacity var(--ml-fast) var(--ml-ease);
}

.more:hover { text-decoration: underline; }

.more:active { opacity: 0.65; }
</style>
