<script setup>
/**
 * 顾客领券中心：可领取的活动 + 我的券包。
 * 结算页只展示「已领」的券，之前没有任何入口调用 available/claim，
 * 券只能靠后台直接发，顾客端等于断了一条业务闭环。
 */
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import {
  couponStatus,
  couponType,
  dateTimeText,
  money,
  percentText
} from '@ml/shared'
import { api, session } from '@/session'

const memberId = computed(() => session.user?.memberId || null)

const available = ref([])
const mine = ref([])
const loading = ref(true)
const failed = ref('')
const claimingId = ref(null)
const minePage = ref(1)
const MINE_SIZE = 9
const mineTotal = ref(0)

/** 与结算页保持同一套文案：满减 / 折扣 + 上限 */
function benefitOf(coupon) {
  const threshold = Number(coupon.thresholdAmount || 0)
  if (coupon.type === 'PERCENT') {
    const cap =
      coupon.maxDiscount !== null && coupon.maxDiscount !== undefined
        ? `，最高减 ${money(coupon.maxDiscount)}`
        : ''
    return `满 ${money(threshold)} 可用 · ${percentText(1 - Number(coupon.discountValue || 0))}${cap}`
  }
  return `满 ${money(threshold)} 减 ${money(coupon.discountValue)}`
}

function expireText(value) {
  return dateTimeText(value)
}

async function load(silent = false) {
  if (!memberId.value) return
  if (!silent) loading.value = true
  failed.value = ''
  try {
    const [availableList, minePageData] = await Promise.all([
      api.coupon.available(memberId.value),
      api.coupon.my(memberId.value, minePage.value, MINE_SIZE)
    ])
    available.value = availableList || []
    mine.value = Array.isArray(minePageData) ? minePageData : minePageData?.list || []
    mineTotal.value = Number(minePageData?.total || mine.value.length)
  } catch (e) {
    failed.value = e.message
  } finally {
    loading.value = false
  }
}

async function claim(template) {
  if (!memberId.value || claimingId.value) return
  claimingId.value = template.id
  try {
    await api.coupon.claim(memberId.value, template.id)
    ElMessage.success(`已领取「${template.name}」，可在结算页使用`)
    await load(true)
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    claimingId.value = null
  }
}

onMounted(load)
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />
    <div class="wrap">
      <h1>优惠券</h1>

      <StateBlock
        v-if="!memberId"
        state="empty"
        title="当前账号未绑定会员档案"
        desc="请使用顾客账号登录后领取优惠券"
      >
        <RouterLink to="/login"><el-button size="small">去登录</el-button></RouterLink>
      </StateBlock>

      <template v-else>
        <StateBlock v-if="loading" state="loading" />
        <StateBlock v-else-if="failed" state="error" :desc="failed">
          <el-button size="small" @click="load()">重试</el-button>
        </StateBlock>

        <template v-else>
          <section class="panel">
            <div class="panel-head">
              <h2>可领取</h2>
              <span class="meta">领取后可在结算页抵扣</span>
            </div>
            <StateBlock v-if="available.length === 0" state="empty" title="暂无可领取的优惠券" desc="活动上新后会出现在这里" />
            <div v-else class="cards">
              <article v-for="t in available" :key="t.id" class="card">
                <div class="card-main">
                  <strong>{{ t.name }}</strong>
                  <span class="benefit">{{ benefitOf(t) }}</span>
                  <span class="meta">
                    {{ couponType(t.type) }} · 有效期至 {{ expireText(t.validTo) }}
                    · 每人限领 {{ t.perMemberLimit || 1 }} 张
                  </span>
                </div>
                <el-button
                  type="primary"
                  plain
                  :loading="claimingId === t.id"
                  :disabled="Boolean(claimingId) && claimingId !== t.id"
                  @click="claim(t)"
                >
                  立即领取
                </el-button>
              </article>
            </div>
          </section>

          <section class="panel">
            <div class="panel-head">
              <h2>我的券包</h2>
              <span class="meta">共 {{ mineTotal }} 张</span>
            </div>
            <StateBlock v-if="mine.length === 0" state="empty" title="还没有优惠券" desc="先去上方领取一张" />
            <div v-else class="cards">
              <article
                v-for="c in mine"
                :key="c.id"
                class="card"
                :class="{ muted: c.status !== 'UNUSED' }"
              >
                <div class="card-main">
                  <strong>
                    {{ c.name }}
                    <el-tag
                      size="small"
                      :type="c.status === 'UNUSED' ? 'success' : 'info'"
                      effect="light"
                    >
                      {{ couponStatus(c.status) }}
                    </el-tag>
                  </strong>
                  <span class="benefit">{{ benefitOf(c) }}</span>
                  <span class="meta">
                    <span class="ml-num">{{ c.couponNo }}</span>
                    · 有效期至 {{ expireText(c.expireAt) }}
                    <template v-if="c.orderNo"> · 已用于订单 {{ c.orderNo }}</template>
                  </span>
                </div>
                <RouterLink v-if="c.status === 'UNUSED'" to="/shop">
                  <el-button size="small">去使用</el-button>
                </RouterLink>
              </article>
            </div>
            <div v-if="mineTotal > MINE_SIZE" class="pager">
              <el-pagination
                v-model:current-page="minePage"
                :page-size="MINE_SIZE"
                :total="mineTotal"
                layout="prev, pager, next"
                size="small"
                @current-change="load(true)"
              />
            </div>
          </section>
        </template>
      </template>
    </div>
  </div>
</template>

<style scoped>
.wrap {
  max-width: 900px;
  margin: 0 auto;
  padding: var(--ml-gap-5);
}

h1 {
  margin: 0 0 var(--ml-gap-5);
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.panel {
  padding: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius);
}

.panel-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ml-gap-3);
  margin-bottom: var(--ml-gap-3);
}

.panel-head h2 {
  margin: 0;
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  padding: var(--ml-gap-4);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius);
}

.card.muted {
  opacity: 0.6;
}

.card-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.card-main strong {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 500;
}

.benefit {
  color: var(--ml-brand);
  font-size: var(--ml-fs-sm);
}

.meta {
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
}
.pager {
  display: flex;
  justify-content: center;
  padding: var(--ml-gap-3) 0 0;
}
</style>
