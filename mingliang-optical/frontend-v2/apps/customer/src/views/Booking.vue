<script setup>
import BookingRecords from '@/components/BookingRecords.vue'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { bookingDay, todayText, pastCalendarDay, slotStarted } from '@ml/shared'
import { selectedStoreId, selectStore } from '@/storePref'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import AuthDialog from '@/components/AuthDialog.vue'
import StoreMapLive from '@/components/StoreMapLive.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { distanceMeters, formatDistance, locate } from '@/utils/geo'
import { api, session } from '@/session'

const route = useRoute()
const router = useRouter()
const date = ref(bookingDay(route.query.date))
const stores = ref([])
const loading = ref(true)
const failed = ref('')

const locating = ref(false)
const location = ref(null)
const locationNote = ref('')

const submitting = ref(false)
const authVisible = ref(false)
const pending = ref(null)
const suggesting = ref(false)
const focusedStoreId = selectedStoreId
const cancelling = ref(false)
let preferred = Number(route.query.storeId)

/**
 * 我的预约：进页面先看自己约了什么，再决定要不要再约。
 * 老版本只有号源列表，顾客每次进来都得先翻一遍门店，已经约好的人也看不到自己的预约。
 */
const mine = ref([])
const mineLoading = ref(false)
const mineFailed = ref('')
const minePage = ref(1)
const MINE_SIZE = 8
const mineAllTotal = ref(0)

/** 会话失效后原地重登，登完回到本页继续看预约 */
const loginTo = computed(() => ({ path: '/login', query: { redirect: route.fullPath } }))

const APPT_STATUS = {
  BOOKED: { label: '待就诊', tone: 'wait' },
  ARRIVED: { label: '已到店', tone: 'live' },
  FINISHED: { label: '已完成', tone: 'done' },
  CANCELLED: { label: '已取消', tone: 'off' }
}

function apptStatus(code) {
  return APPT_STATUS[code] || { label: code || '—', tone: 'off' }
}

function isPastAppointment(item) {
  return slotStarted(item.appointDate, item.startTime, nowTick.value)
}

/** 过了时点还挂着 BOOKED 的（历史演示数据常见）标成已过期，别再显示"待就诊"误导人 */
function apptView(item) {
  if (item.status === 'BOOKED' && isPastAppointment(item)) {
    return { label: '已过期', tone: 'off' }
  }
  return apptStatus(item.status)
}

/** 号源接口里已经带了门店名与验光师名单，直接复用，避免为列表再打一轮请求 */
function storeNameOf(id) {
  return stores.value.find((s) => Number(s.storeId) === Number(id))?.storeName || `门店 #${id}`
}

function optometristNameOf(storeId, optometristId) {
  const store = stores.value.find((s) => Number(s.storeId) === Number(storeId))
  const hit = (store?.optometrists || []).find((o) => Number(o.id) === Number(optometristId))
  return hit?.name || `验光师 #${optometristId}`
}

function hhmm(time) {
  return String(time || '').slice(0, 5) || '—'
}

/** 未来的待就诊排最前（最近的在前），过期的待就诊次之，已完成垫底；已取消不占位置 */
const mineSorted = computed(() => {
  const group = (a) => {
    const live = a.status === 'BOOKED' || a.status === 'ARRIVED'
    if (live && !isPastAppointment(a)) return 0
    if (live) return 1
    return 2
  }
  const list = mine.value
    .filter((a) => a.status !== 'CANCELLED')
    .sort((a, b) => {
      const ga = group(a)
      const gb = group(b)
      if (ga !== gb) return ga - gb
      const left = `${a.appointDate} ${a.startTime}`
      const right = `${b.appointDate} ${b.startTime}`
      return ga === 0 ? left.localeCompare(right) : right.localeCompare(left)
    })
  return list
})

const mineCancelled = computed(() => mine.value.filter((a) => a.status === 'CANCELLED').length)

async function loadMine() {
  const memberId = session.user?.memberId
  if (!session.authed || !memberId) {
    mine.value = []
    return
  }
  mineLoading.value = true
  mineFailed.value = ''
  try {
    const data = await api.appointment.my(memberId, minePage.value, MINE_SIZE)
    mine.value = Array.isArray(data) ? data : data?.list || []
    mineAllTotal.value = Number(data?.total || mine.value.length)
  } catch (e) {
    // 401 已由会话失效钩子复位登录态，模板会切到"重新登录"提示；
    // 这里再显示"读取失败 + 重试"只会让人去点一个必然失败的按钮。
    mineFailed.value = e.code === 401 ? '' : e.message
    mine.value = []
    mineAllTotal.value = 0
  } finally {
    mineLoading.value = false
  }
}

async function cancelMine(item) {
  if (cancelling.value) return
  cancelling.value = true
  const label = `${storeNameOf(item.storeId)} ${item.appointDate} ${hhmm(item.startTime)}`
  try {
    await ElMessageBox.confirm(`确定取消「${label}」的预约吗？号源会立即释放给其他顾客。`, '取消预约', {
      confirmButtonText: '确定取消',
      cancelButtonText: '再想想',
      type: 'warning'
    })
  } catch {
    cancelling.value = false
    return
  }
  try {
    await api.appointment.cancel(item.id, session.user?.memberId)
    ElMessage.success('预约已取消')
    await Promise.all([loadMine(), loadAvailability()])
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 409) await Promise.all([loadMine(), loadAvailability()])
  } finally {
    cancelling.value = false
  }
}

/** 已到店/已完成/已过期/已取消的预约不再提供操作，避免点了必失败 */
function canCancel(item) {
  return item.status === 'BOOKED' && !isPastAppointment(item)
}

/** 计算距离并排序：无定位时保持门店原始顺序，不假装有距离 */
const ranked = computed(() => {
  const list = stores.value.map((s) => {
    let meters = null
    if (location.value && s.longitude != null && s.latitude != null) {
      meters = distanceMeters(location.value.lng, location.value.lat, Number(s.longitude), Number(s.latitude))
    }
    return { ...s, meters, distanceText: formatDistance(meters) }
  })
  if (location.value) {
    list.sort((a, b) => (a.meters ?? Infinity) - (b.meters ?? Infinity))
  }
  list.sort((a, b) => Number(b.storeId === focusedStoreId.value) - Number(a.storeId === focusedStoreId.value))
  return list
})

/** 最近且有号的门店：推荐必须能约，否则提示没有意义 */
/** 最近的可约门店：必须还有"没过去且能约"的号，否则推荐出来点不动 */
const recommended = computed(() => {
  for (const store of ranked.value) {
    const next = (store.slots || []).find((slot) => slot.state === 'AVAILABLE' && !isPastSlot(slot))
    if (next) return { ...store, earliest: next }
  }
  return null
})

/** 列表与地图共用同一份带「最近」标记的数据，避免两处高亮不一致 */
const displayStores = computed(() =>
  ranked.value.map((s) => ({ ...s, isNearest: s.storeId === recommended.value?.storeId }))
)

let availabilitySeq = 0
async function loadAvailability(targetDate = date.value) {
  const seq = ++availabilitySeq
  loading.value = true
  failed.value = ''
  try {
    const rows = await api.publicStore.availability(targetDate)
    if (seq !== availabilitySeq) return
    stores.value = rows || []
    if (preferred && stores.value.some(s => s.storeId === preferred)) selectStore(preferred)
    preferred = null
    if (!stores.value.some(s => s.storeId === focusedStoreId.value) && stores.value.length) selectStore(stores.value[0].storeId)
    syncSelection()
  } catch (e) {
    if (seq !== availabilitySeq) return
    failed.value = e.message
    stores.value = []
  } finally {
    if (seq === availabilitySeq) loading.value = false
  }
}

function syncSelection() {
  if (route.path !== '/booking' || preferred) return
  const storeId = focusedStoreId.value
  if (route.query.date !== date.value || Number(route.query.storeId || 0) !== Number(storeId)) {
    router.replace({ query: { ...route.query, date: date.value, storeId } })
  }
}

async function doLocate(silent = false) {
  locating.value = true
  locationNote.value = ''
  const result = await locate()
  locating.value = false
  if (result.ok) {
    location.value = { lng: result.lng, lat: result.lat, accuracy: result.accuracy }
    if (!silent) ElMessage.success('已定位，门店按距离排序')
  } else {
    location.value = null
    locationNote.value = result.message
    if (!silent) ElMessage.warning(result.message)
  }
}

/** 当天无号时向后找 7 天，找到第一个有号的日期 */
async function suggestNextDate() {
  const base = Date.parse(date.value)
  const storeId = focusedStoreId.value
  let failedDays = 0
  for (let i = 1; i <= 7; i++) {
    if (base !== Date.parse(date.value) || storeId !== focusedStoreId.value) return ''
    const text = todayText(i, base)
    try {
      const list = await api.publicStore.availability(text)
      if (list?.some(s => (!storeId || s.storeId === storeId) && (s.remaining ?? s.availableCount) > 0)) return text
    } catch { failedDays++ }
  }
  if (failedDays) throw new Error('部分日期号源查询失败，请稍后重试')
  return ''
}

async function gotoNextDate() {
  // 逐天探测要连发多次请求，无 loading 时重复点击会并发探测并互相覆盖 date
  if (suggesting.value) return
  suggesting.value = true
  try {
    const start = date.value
    const store = focusedStoreId.value
    const next = await suggestNextDate()
    if (date.value !== start || store !== focusedStoreId.value) return
    if (!next) {
      ElMessage.info('近 7 天暂时没有可预约的号源，建议直接致电门店')
      return
    }
    date.value = next
    ElMessage.success(`已为你切到最近有号的日期：${next}`)
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    suggesting.value = false
  }
}

/** 点击地图上的门店标注：高亮并滚动到该门店号源，避免点了没反应 */
function focusStore(storeId) {
  const id = Number(storeId)
  selectStore(id)
  const el = document.getElementById(`store-${id}`)
  if (el) el.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

/**
 * 当天已经过去的时段：09:00 的号在 18:00 还能点，属于明显的体验漏洞。
 * 每分钟刷新一次 nowTick，让"过点"随时间自动变灰，不用刷新页面。
 */
const nowTick = ref(Date.now())
let clockTimer = null

function isPastSlot(slot) {
  return slotStarted(date.value, slot?.startTime, nowTick.value)
}

function slotLabel(slot) {
  if (isPastSlot(slot)) return '已过点'
  return slot.state === 'AVAILABLE' ? '有号' : '约满'
}

function pickSlot(store, slot) {
  if (slot.state !== 'AVAILABLE') return
  if (isPastSlot(slot)) {
    ElMessage.warning('这个时段已经过了，换个时间或日期吧')
    return
  }
  selectStore(store.storeId)
  pending.value = { store, slot, date: date.value }
  if (!session.authed) {
    authVisible.value = true
    return
  }
  submitBooking()
}

async function submitBooking() {
  if (submitting.value) return
  const target = pending.value
  const memberId = session.user?.memberId
  if (!target || !memberId) {
    ElMessage.warning('无法确定会员身份，请重新登录')
    return
  }
  if (target.date !== date.value || slotStarted(target.date, target.slot.startTime)) return ElMessage.warning('请重新选择时段')
  submitting.value = true
  try {
    await api.appointment.create({
      memberId,
      storeId: target.store.storeId,
      optometristId: target.slot.optometristId,
      slotId: target.slot.slotId
    })
    ElMessage.success(`预约成功：${target.store.storeName} ${target.date} ${hhmm(target.slot.startTime)}`)
    // 留在本页刷出「我的预约」，比直接把人甩到订单页更符合预期：
    // 刚约完最想确认的是"到底约上了没有、约在哪家店"。
    await Promise.all([loadMine(), loadAvailability()])
  } catch (e) {
    ElMessage.error(e.message)
    // 号源可能刚被占走，刷新当前日期让用户看到真实余量
    await Promise.all([loadAvailability(), loadMine()])
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  clockTimer = setInterval(() => {
    nowTick.value = Date.now()
    if (date.value < todayText()) date.value = todayText()
  }, 10000)
  await Promise.all([loadAvailability(), doLocate(true), loadMine()])
})

onUnmounted(() => {
  if (clockTimer) clearInterval(clockTimer)
  clockTimer = null
})

watch(date, (v) => loadAvailability(v))
watch(focusedStoreId, syncSelection)
watch(() => route.query, query => {
  if (route.path !== '/booking') return
  if (query.date) date.value = bookingDay(query.date)
  if (stores.value.some(s => s.storeId === Number(query.storeId))) selectStore(query.storeId)
})

// 掉线后重新登录（本页"去登录"或别处登录）回到本页时，把"我的预约"补上
watch(
  () => session.authed,
  (authed) => {
    if (authed) loadMine()
  }
)
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />

    <div class="wrap">
      <header class="head">
        <div>
          <h1>预约验光</h1>
        </div>
        <div class="head-actions">
          <el-date-picker v-model="date" :disabled-date="pastCalendarDay" :disabled="submitting" type="date" value-format="YYYY-MM-DD" :clearable="false" />
          <el-button :loading="locating" @click="doLocate(false)">
            {{ location ? '重新定位' : '获取我的位置' }}
          </el-button>
        </div>
      </header>

      <!-- 我的预约：进页面先看到"我已经约了什么"，再决定要不要再约 -->
      <BookingRecords
        :authed="session.authed" :login-to="loginTo" :loading="mineLoading" :error="mineFailed"
        :records="mineSorted" :total="mineAllTotal" :size="MINE_SIZE" :page="minePage" :cancelled="mineCancelled"
        :hhmm="hhmm" :store-name-of="storeNameOf" :optometrist-name-of="optometristNameOf"
        :appt-view="apptView" :can-cancel="canCancel" :cancelling="cancelling"
        @retry="loadMine" @page="(page) => { minePage = page; loadMine() }" @cancel="cancelMine"
      />

      <div v-if="locationNote" class="notice warn">
        <span>{{ locationNote }}</span>
        <el-button size="small" text type="primary" :loading="locating" @click="doLocate(false)">重试</el-button>
      </div>

      <StoreMapLive
        :stores="displayStores"
        :user="location"
        :locating="locating"
        height="300px"
        @pick="focusStore"
        @locate="doLocate(false)"
      />

      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="loadAvailability()">重试</el-button>
      </StateBlock>

      <template v-else>
        <div v-if="recommended && (!focusedStoreId || recommended.storeId === focusedStoreId)" class="recommend">
          <div class="rec-info">
            <span class="rec-tag">推荐</span>
            <div>
              <strong>{{ recommended.storeName }}</strong>
              <span class="rec-meta">
                {{ location ? `距你 ${recommended.distanceText}` : '未定位，按门店顺序' }} ·
                最早 {{ recommended.earliest.startTime }}（{{ recommended.earliest.optometristName }}）
              </span>
            </div>
          </div>
          <el-button type="primary" :loading="submitting" @click="pickSlot(recommended, recommended.earliest)">
            约最早号源
          </el-button>
        </div>

        <div v-else class="notice warn">
          <span>
            <span class="ml-num">{{ date }}</span> {{ focusedStoreId ? storeNameOf(focusedStoreId) : '' }} 暂无可预约时段，可换日期或选择其他门店
          </span>
          <el-button size="small" plain :loading="suggesting" @click="gotoNextDate">看最近有号的日期</el-button>
        </div>

        <section class="panel">
          <div class="panel-head">
            <h2>门店与号源</h2>
            <span class="meta"><span class="ml-num">{{ ranked.length }}</span> 家营业中</span>
          </div>

          <div
            v-for="s in displayStores"
            :id="`store-${s.storeId}`"
            :key="s.storeId"
            class="store"
            :class="{ best: s.isNearest, focused: focusedStoreId === Number(s.storeId) }"
          >
            <div class="store-main">
              <div class="store-name">
                <strong>{{ s.storeName }}</strong>
                <span v-if="s.storeId === focusedStoreId" class="badge">当前门店</span>
                <el-button v-else link type="primary" @click="focusStore(s.storeId)">选此门店</el-button>
                <span v-if="s.isNearest" class="badge">可预约</span>
                <span class="dist ml-num">{{ location ? s.distanceText : '—' }}</span>
              </div>
              <p class="store-addr">{{ s.city }} · {{ s.address }}</p>
              <p class="store-hours">{{ s.businessHours }} · {{ s.phone }}</p>
            </div>

            <div v-if="s.slots.length === 0" class="no-slot">当天未排班</div>
            <div v-else class="slots">
              <button
                v-for="slot in s.slots"
                :key="slot.slotId"
                class="slot"
                :class="{ full: slot.state !== 'AVAILABLE', past: isPastSlot(slot) }"
                :disabled="slot.state !== 'AVAILABLE' || submitting || isPastSlot(slot)"
                @click="pickSlot(s, slot)"
              >
                <span class="t ml-num">{{ slot.startTime }}</span>
                <span class="o">{{ slot.optometristName }}</span>
                <span class="st">{{ slotLabel(slot) }}</span>
              </button>
            </div>
          </div>

          <p v-if="ranked.length === 0" class="empty">这个日期没有营业门店</p>
        </section>

        <p class="tip">
          定位仅在本机计算距离，不会上传你的位置。
        </p>
      </template>
    </div>

    <AuthDialog
      v-model="authVisible"
      title="登录后完成预约"
      @success="submitBooking"
    />
  </div>
</template>

<style scoped>
.wrap {
  max-width: 900px;
  margin: 0 auto;
  padding: var(--ml-gap-5);
}

.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
}

/* 窄屏：标题与日期选择器分两行，否则 h1 会被挤成一个字一行 */
@media (max-width: 680px) {
  .head {
    flex-wrap: wrap;
    align-items: flex-start;
  }

  .head h1 {
    white-space: nowrap;
  }

  .head-actions {
    width: 100%;
  }

  .head-actions > * {
    flex: 1 1 auto;
  }
}

h1 {
  margin: 0;
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.head-actions {
  display: flex;
  gap: var(--ml-gap-2);
}

.notice {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-3);
  padding: 10px 14px;
  border-radius: var(--ml-radius);
  font-size: var(--ml-fs-sm);
  margin: var(--ml-gap-3) 0;
}

.notice.warn {
  background: var(--ml-warning-soft);
  color: var(--ml-warning);
}

.recommend {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  padding: var(--ml-gap-4);
  margin: var(--ml-gap-4) 0;
  background: var(--ml-surface);
  border: 1px solid var(--ml-brand-line);
  border-radius: var(--ml-radius-lg);
}

.rec-info {
  display: flex;
  align-items: center;
  gap: var(--ml-gap-3);
}

.rec-tag {
  padding: 2px 10px;
  border-radius: var(--ml-radius-pill);
  background: var(--ml-brand);
  color: #fff;
  font-size: var(--ml-fs-xs);
}

.rec-info strong {
  display: block;
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.rec-meta {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.panel {
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  overflow: hidden;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--ml-gap-3) var(--ml-gap-4);
  border-bottom: 1px solid var(--ml-line);
}

.panel-head h2 {
  margin: 0;
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.meta {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.store {
  display: grid;
  grid-template-columns: 1fr 1.1fr;
  gap: var(--ml-gap-4);
  padding: var(--ml-gap-4);
  border-bottom: 1px solid var(--ml-line);
}

.store:last-child {
  border-bottom: none;
}

.store.best {
  background: linear-gradient(0deg, var(--ml-brand-soft), var(--ml-brand-soft));
}

.store.focused {
  outline: 2px solid var(--ml-brand);
  outline-offset: -2px;
}

.store-name {
  display: flex;
  align-items: center;
  gap: 8px;
}

.store-name strong {
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.badge {
  font-size: var(--ml-fs-xs);
  padding: 1px 8px;
  border-radius: var(--ml-radius-pill);
  background: var(--ml-brand);
  color: #fff;
}

.dist {
  margin-left: auto;
  font-size: var(--ml-fs-sm);
  color: var(--ml-brand);
}

.store-addr,
.store-hours {
  margin: 6px 0 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.slots {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 8px;
  align-content: start;
}

.slot {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border-radius: var(--ml-radius);
  border: 1px solid var(--ml-line);
  background: var(--ml-surface);
  cursor: pointer;
  text-align: left;
  transition: border-color var(--ml-fast) var(--ml-ease),
    background-color var(--ml-fast) var(--ml-ease),
    transform var(--ml-fast) var(--ml-ease);
}

.slot:hover:not(:disabled) {
  border-color: var(--ml-brand);
  background: var(--ml-brand-soft);
  transform: translateY(-1px);
}

.slot:active:not(:disabled) {
  transform: scale(0.985);
}

.slot.full {
  background: var(--ml-surface-2);
  color: var(--ml-ink-3);
  cursor: not-allowed;
}

.slot .t {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink);
}

.slot .o {
  font-size: 11px;
  color: var(--ml-ink-3);
}

.slot .st {
  font-size: 11px;
  color: var(--ml-brand);
}

.slot.full .st {
  color: var(--ml-ink-3);
}

/* 当天已经过去的时段：灰掉但保留时段信息，别让人以为今天还有号 */
.slot.past {
  background: var(--ml-surface-2);
  border-style: dashed;
  opacity: 0.55;
  cursor: not-allowed;
}

.slot.past .t,
.slot.past .o,
.slot.past .st {
  color: var(--ml-ink-3);
  text-decoration: line-through;
}

.no-slot,
.empty {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
  display: grid;
  place-items: center;
  padding: 8px;
}

.tip {
  margin-top: var(--ml-gap-4);
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
  line-height: 1.7;
}

@media (max-width: 760px) {
  .wrap { padding: 14px; }
  .head-actions, .store-name, .recommend, .notice, .rec-info { flex-wrap: wrap; }
  .store { grid-template-columns: minmax(0, 1fr); }
}
</style>
