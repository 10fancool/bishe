<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText } from '@ml/shared'
import { api, session } from '@/session'

const router = useRouter()

const memberId = computed(() => session.user?.memberId || null)
const messages = ref([])
const page = ref(1)
const pageSize = ref(10)
const total = ref(0)
const loading = ref(true)
const failed = ref('')
const readingId = ref(null)
const readingAll = ref(false)

const unreadCount = computed(
  () => messages.value.filter((m) => Number(m.readFlag) === 0).length
)

const TYPE_LABELS = {
  ORDER: '订单',
  PICKUP: '取镜',
  POINT: '积分',
  SYSTEM: '系统',
  MARKETING: '活动',
  APPOINTMENT: '预约'
}

/** 连续翻页时丢弃过期响应，避免旧页数据覆盖新页 */
let loadSeq = 0

async function load(silent = false) {
  if (!memberId.value) {
    loading.value = false
    return
  }
  const seq = ++loadSeq
  if (!silent) loading.value = true
  failed.value = ''
  try {
    const data = await api.notify.list(memberId.value, page.value, pageSize.value)
    if (seq !== loadSeq) return
    messages.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total || 0)
  } catch (e) {
    if (seq !== loadSeq) return
    failed.value = e.message
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

async function readAll() {
  if (!memberId.value || unreadCount.value === 0 || readingAll.value) return
  readingAll.value = true
  try {
    await api.notify.readAll(memberId.value)
    ElMessage.success('已全部标为已读')
    await load(true)
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    readingAll.value = false
  }
}

/** 点击消息：先标记已读，有关联订单则直接跳订单详情 */
async function openMessage(message) {
  if (readingId.value) return
  readingId.value = message.id
  try {
    if (Number(message.readFlag) === 0) {
      // 后端 /trade/notify/read-one 同时校验 memberId 与 id
      await api.notify.readOne(message.id, memberId.value)
      message.readFlag = 1
    }
    const orderNo = message.orderNo || message.bizNo || ''
    const orderLinked = ['ORDER', 'PICKUP'].includes(message.type) && orderNo
    if (orderLinked) {
      router.push(`/orders/${orderNo}`)
    }
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    readingId.value = null
  }
}

function typeLabel(code) {
  return TYPE_LABELS[code] || code || '通知'
}

function orderNoOf(message) {
  return message.orderNo || message.bizNo || ''
}

function isOrderLinked(message) {
  return ['ORDER', 'PICKUP'].includes(message.type) && Boolean(orderNoOf(message))
}

onMounted(() => load())
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />
    <div class="wrap">
      <header class="head">
        <div>
          <h1>消息中心</h1>
          <p class="sub">未读 <span class="ml-num">{{ unreadCount }}</span> 条</p>
        </div>
        <el-button
          :disabled="unreadCount === 0"
          :loading="readingAll"
          @click="readAll"
        >
          全部已读
        </el-button>
      </header>

      <StateBlock
        v-if="!memberId"
        state="empty"
        title="当前账号未绑定会员档案"
        desc="员工账号收不到顾客通知，请用顾客账号登录后查看"
      >
        <RouterLink to="/login"><el-button size="small">切换账号</el-button></RouterLink>
      </StateBlock>

      <StateBlock v-else-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load()">重试</el-button>
      </StateBlock>

      <StateBlock
        v-else-if="messages.length === 0"
        state="empty"
        title="暂无消息"
      >
        <RouterLink to="/shop"><el-button size="small">去选镜</el-button></RouterLink>
      </StateBlock>

      <div v-else>
        <div class="list">
          <article
            v-for="m in messages"
            :key="m.id"
            class="message"
            :class="{ unread: Number(m.readFlag) === 0, linked: isOrderLinked(m) }"
            @click="openMessage(m)"
          >
            <span class="dot" />
            <div class="body">
              <div class="title-row">
                <strong>{{ m.title }}</strong>
                <span class="type">{{ typeLabel(m.type) }}</span>
                <span class="time ml-num">{{ dateTimeText(m.createTime) }}</span>
              </div>
              <p class="content">{{ m.content }}</p>
              <p v-if="isOrderLinked(m)" class="order-link">
                查看订单 {{ orderNoOf(m) }} →
              </p>
            </div>
          </article>
        </div>

        <div v-if="total > pageSize" class="pager">
          <el-pagination
            v-model:current-page="page"
            :page-size="pageSize"
            :total="total"
            layout="prev, pager, next"
            size="small"
            @current-change="load(true)"
          />
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.wrap {
  max-width: 860px;
  margin: 0 auto;
  padding: var(--ml-gap-5);
}

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-5);
}

h1 {
  margin: 0;
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.sub {
  margin: 6px 0 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.message {
  display: flex;
  gap: var(--ml-gap-3);
  padding: var(--ml-gap-4);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius);
  transition: border-color var(--ml-fast) var(--ml-ease),
    box-shadow var(--ml-fast) var(--ml-ease),
    transform var(--ml-fast) var(--ml-ease);
}

.message.linked {
  cursor: pointer;
}

.message.linked:hover {
  border-color: var(--ml-brand-line);
  transform: translateY(-1px);
  box-shadow: var(--ml-shadow-2);
}

.message.linked:active {
  transform: scale(0.985);
}

.message.unread {
  background: var(--ml-brand-soft);
  border-color: var(--ml-brand-line);
}

.dot {
  width: 8px;
  height: 8px;
  margin-top: 6px;
  border-radius: 50%;
  background: var(--ml-line-strong);
  flex-shrink: 0;
}

.message.unread .dot {
  background: var(--ml-brand);
}

.body {
  flex: 1;
  min-width: 0;
}

.title-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.title-row strong {
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.type {
  padding: 1px 8px;
  border-radius: var(--ml-radius-pill);
  background: var(--ml-surface-2);
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
}

.message.unread .type {
  background: var(--ml-surface);
  color: var(--ml-brand);
}

.time {
  margin-left: auto;
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.content {
  margin: 6px 0 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
  line-height: 1.6;
}

.order-link {
  margin: 6px 0 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-brand);
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: var(--ml-gap-4);
}
</style>
