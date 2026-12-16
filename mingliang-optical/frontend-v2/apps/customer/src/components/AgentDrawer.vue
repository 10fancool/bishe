<script setup>
import { nextTick, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { slotStarted, rxBlockReason } from '@ml/shared'
import { api, session, isCustomer } from '@/session'

const props = defineProps({
  modelValue: Boolean,
  preset: { type: String, default: '' },
  title: { type: String, default: '配镜顾问' },
  storeId: Number,
  date: String,
  spuId: Number,
  recordId: Number
})
const emit = defineEmits(['update:modelValue', 'booked'])
const messages = ref([])
const input = ref('')
const sending = ref(false)
const booking = ref(false)
const listRef = ref(null)
const booked = ref(new Set())
const records = ref([])
const recordChoice = ref(null)
const recordsLoading = ref(false)
const recordsError = ref('')
const source = { UNAVAILABLE: '查询未完成', DIRECT: '业务查询', MODEL: '智能顾问', FALLBACK: '模型暂不可用，本次由本地服务回答' }

async function loadRecords(open) {
  if (!open || recordsLoading.value || !isCustomer.value) return
  const id = sessionId
  recordsLoading.value = true
  recordsError.value = ''
  try {
    const data = await api.optometry.mine()
    if (id !== sessionId) return
    records.value = (data ?? []).map(r => ({
      id: r.id,
      label: [r.examDate, r.recordNo, rxBlockReason(r)].filter(Boolean).join(' · ')
    }))
  } catch {
    if (id === sessionId) recordsError.value = '报告加载失败，请重新展开选择。'
  } finally {
    if (id === sessionId) recordsLoading.value = false
  }
}
let sessionId

// 一次渲染可能同时打开抽屉并换商品。先切换上下文，再发预设问题。
watch([
  () => props.modelValue, () => session.user?.memberId, () => props.preset,
  () => props.storeId, () => props.date, () => props.spuId, () => props.recordId
], ([open, ...context], previous) => {
  if (!sessionId || context.some((value, index) => value !== previous[index + 1])) {
    sessionId = crypto.randomUUID?.() ?? 'c-' + Date.now() + '-' + Math.random().toString(36).slice(2)
    messages.value = []
    input.value = ''
    booked.value = new Set()
    records.value = []
    recordsError.value = ''
    recordsLoading.value = false
    recordChoice.value = null
    sending.value = false
  }
  if (open && isCustomer.value && props.preset && !messages.value.length) send(props.preset)
}, { immediate: true })

async function scrollBottom() {
  await nextTick()
  if (listRef.value) listRef.value.scrollTop = listRef.value.scrollHeight
}

async function send(text, refresh = false) {
  const content = (text ?? input.value).trim()
  if (!content || sending.value || !isCustomer.value) return
  const id = sessionId
  messages.value.push({ role: 'user', text: content })
  if (!refresh) input.value = ''
  sending.value = true
  scrollBottom()
  try {
    const { storeId, date, spuId } = props
    const recordId = props.recordId ?? recordChoice.value ?? undefined
    const data = await api.agent.chat(id, content, { storeId, date, spuId, recordId })
    if (sessionId !== id) return
    messages.value.push({
      role: 'assistant', text: data.answer, source: source[data.source] || (data.fallback ? source.FALLBACK : ''), slots: data.slots,
      steps: (data.steps || []).map(s => s.tool)
    })
  } catch (e) {
    if (sessionId !== id) return
    if (!refresh) input.value = content
    messages.value.push({ role: 'assistant', text: '暂时无法回答，问题已保留，可稍后重试。', error: true })
  } finally {
    if (sessionId === id) {
      sending.value = false
      scrollBottom()
    }
  }
}

function description(slot) {
  return [slot.storeName, slot.optometristName, slot.date, slot.startTime.slice(0, 5) + '–' + slot.endTime.slice(0, 5)].join(' · ')
}

async function confirmSlot(slot) {
  if (booking.value || booked.value.has(slot.slotId)) return
  const id = sessionId
  booking.value = true
  try {
    await ElMessageBox.confirm(description(slot), '确认验光预约', { confirmButtonText: '确认预约', cancelButtonText: '返回' })
    if (id !== sessionId || !isCustomer.value || !props.modelValue) return
    const { slotId, storeId, optometristId, date, startTime } = slot
    if (slotStarted(date, startTime)) return ElMessage.warning('时段已过，请重新查询')
    const result = await api.appointment.create({
      memberId: session.user.memberId, storeId, optometristId, slotId, source: 'AGENT'
    })
    if (id !== sessionId) return
    if (result?.status !== 'BOOKED') return ElMessage.warning('请在我的预约核对最新状态')
    booked.value.add(slotId)
    ElMessage.success('预约成功，可在我的预约查看')
    emit('booked')
  } catch (e) {
    if (id !== sessionId || !(e instanceof Error)) return
    if (e.code === 409 || /已约满|时段已过|日期已过/.test(e.message)) {
      for (const message of messages.value) {
        if (message.slots) message.slots = message.slots.filter(s => s.slotId !== slot.slotId)
      }
      messages.value.push({ role: 'assistant', text: e.message + '，请核对我的预约或重新选择时段。', error: true })
      emit('booked')
      await send('重新查询可约时段 ' + slot.date, true)
    } else ElMessage.error(e.message + '，请在我的预约核对后再试')
  } finally {
    booking.value = false
  }
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    :title="title"
    size="min(440px, 100vw)"
    @update:model-value="(v) => emit('update:modelValue', v)"
  >
    <div v-if="!isCustomer">请先登录顾客账号。<RouterLink to="/login?redirect=/home">去登录</RouterLink></div>
    <div v-else class="chat">
      <div ref="listRef" class="list">
        <div v-if="messages.length === 0" class="empty">
          <p>可以问我：</p>
          <ul>
            <li>按我的处方该选什么折射率？</li>
            <li>这副镜架适合什么脸型？</li>
            <li>定制片要等几天？</li>
          </ul>
        </div>

        <div v-for="(m, i) in messages" :key="i" class="msg" :class="m.role">
          <p class="bubble" :class="{ error: m.error }">{{ m.text }}</p>
          <small v-if="m.source">{{ m.source }}</small>
          <div v-for="slot in m.slots" :key="slot.slotId" class="slot">
            <span>{{ description(slot) }}</span>
            <el-button size="small" :disabled="booking || sending || booked.has(slot.slotId)" @click="confirmSlot(slot)">
              {{ booked.has(slot.slotId) ? '已预约' : '选择时段' }}
            </el-button>
          </div>
          <div v-if="m.steps?.length" class="steps">
            <span v-for="(s, j) in m.steps" :key="j" class="chip">{{ s === 'create_appointment' ? '查询可约时段' : s }}</span>
          </div>
        </div>

        <div v-if="sending" class="msg assistant">
          <p class="bubble loading">正在查询…</p>
        </div>
      </div>

      <div class="links">
        <RouterLink :to="{ path: '/booking', query: { storeId, date } }">我的预约</RouterLink>
        <RouterLink to="/shop">选择镜架</RouterLink>
        <RouterLink to="/orders">我的订单</RouterLink>
      </div>
      <div v-if="spuId" class="rx-picker">
        <el-select v-model="recordChoice" clearable placeholder="使用最近一次报告" aria-label="选择验光报告"
          :loading="recordsLoading" :disabled="sending || booking" @visible-change="loadRecords">
          <el-option v-for="rx in records" :key="rx.id" :value="rx.id" :label="rx.label" />
        </el-select>
        <el-button :disabled="sending || booking" @click="send('按所选报告和镜架计算折射率和工期')">计算工期</el-button>
      </div>
      <small v-if="recordsError">{{ recordsError }}</small>
      <div class="composer">
        <el-input
          v-model="input" maxlength="500"
          placeholder="我该选多少折射率？"
          :disabled="sending || booking"
          @keyup.enter="!$event.isComposing && send()"
        />
        <el-button type="primary" :disabled="booking" :loading="sending" @click="send()">发送</el-button>
      </div>
      <p class="foot">请勿输入手机号、取镜码或具体度数。配镜建议仅供参考，以门店验配师确认为准。</p>
    </div>
  </el-drawer>
</template>

<style scoped>
.chat {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.list {
  flex: 1;
  overflow: auto;
  padding-right: 4px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.empty {
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-sm);
}

.empty ul {
  margin: 8px 0 0;
  padding-left: 18px;
  line-height: 1.9;
}

.msg {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.msg.user {
  align-items: flex-end;
}

.bubble {
  margin: 0;
  padding: 10px 14px;
  border-radius: 12px;
  font-size: var(--ml-fs-sm);
  line-height: 1.7;
  max-width: 96%;
  white-space: pre-wrap;
}

.msg.user .bubble {
  background: var(--ml-brand);
  color: #fff;
  border-bottom-right-radius: 4px;
}

.msg.assistant .bubble {
  background: var(--ml-surface-2);
  color: var(--ml-ink);
  border-bottom-left-radius: 4px;
}

.bubble.error {
  background: var(--ml-danger-soft);
  color: var(--ml-danger);
}

.bubble.loading {
  color: var(--ml-ink-3);
}

.steps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.chip {
  font-family: var(--ml-font-num);
  font-size: 11px;
  padding: 2px 8px;
  border-radius: var(--ml-radius-pill);
  background: var(--ml-brand-soft);
  color: var(--ml-brand);
}

.slot, .links {
  display: flex;
  gap: 10px;
  align-items: center;
  justify-content: space-between;
  font-size: var(--ml-fs-sm);
}
.slot {
  padding: 10px;
  border: 1px solid var(--ml-line);
  border-radius: 10px;
}
.links { margin-top: 12px; }
.links a { color: var(--ml-brand); }
.bubble, .slot { overflow-wrap: anywhere; box-sizing: border-box; }
.rx-picker, .composer {
  display: flex;
  gap: 8px;
  margin-top: var(--ml-gap-4);
}

.foot {
  margin: 8px 0 0;
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}
</style>
