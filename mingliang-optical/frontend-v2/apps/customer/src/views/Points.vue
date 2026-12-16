<script setup>
import { computed, onMounted, ref } from 'vue'
import TopBar from '@/components/TopBar.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText } from '@ml/shared'
import { api, session } from '@/session'

const memberId = computed(() => session.user?.memberId || null)
const member = ref(null)
const logs = ref([])
const page = ref(1)
const pageSize = ref(10)
const total = ref(0)
const loading = ref(true)
const failed = ref('')

const balance = computed(() => Number(member.value?.points || 0))

async function load() {
  if (!memberId.value) {
    loading.value = false
    return
  }
  loading.value = true
  failed.value = ''
  try {
    const [memberData, pointData] = await Promise.all([
      api.member.detail(memberId.value),
      api.member.points(memberId.value, page.value, pageSize.value)
    ])
    member.value = memberData
    logs.value = Array.isArray(pointData) ? pointData : pointData?.list || []
    total.value = Number(pointData?.total || 0)
  } catch (e) {
    failed.value = e.message
  } finally {
    loading.value = false
  }
}

function changeText(value) {
  const n = Number(value || 0)
  return `${n > 0 ? '+' : ''}${n}`
}

function changeClass(value) {
  const n = Number(value || 0)
  if (n > 0) return 'up'
  if (n < 0) return 'down'
  return ''
}

onMounted(load)
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />
    <div class="wrap">
      <header class="head">
        <div>
          <h1>我的积分</h1>
        </div>
        <RouterLink to="/shop"><el-button type="primary" plain>去选镜</el-button></RouterLink>
      </header>

      <section class="rules">
        <h2>积分规则</h2>
        <ul>
          <li><strong>100 积分抵 1 元</strong>，结算时可用。</li>
          <li>单笔订单<strong>最多抵扣订单金额的 20%</strong>，且须为 100 的整数倍。</li>
          <li>支付成功后按<strong>实付金额 1 元积 1 分</strong>。</li>
        </ul>
      </section>

      <StateBlock
        v-if="!memberId"
        state="empty"
        title="当前账号未绑定会员档案"
        desc="员工账号没有会员积分，请用顾客账号登录后查看"
      >
        <RouterLink to="/login"><el-button size="small">切换账号</el-button></RouterLink>
      </StateBlock>

      <StateBlock v-else-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <template v-else>
        <section class="summary">
          <div class="balance">
            <span class="label">可用积分</span>
            <strong class="num ml-num">{{ balance }}</strong>
          </div>
          <div class="meta-card">
            <div>
              <span class="k">会员等级</span>
              <strong>{{ member?.level || '—' }}</strong>
            </div>
            <div>
              <span class="k">会员手机号</span>
              <strong class="ml-num">{{ member?.phone || '—' }}</strong>
            </div>
          </div>
        </section>

        <section class="panel">
          <div class="panel-head">
            <h2>积分流水</h2>
            <span class="meta">共 <span class="ml-num">{{ total }}</span> 条</span>
          </div>

          <StateBlock
            v-if="logs.length === 0"
            state="empty"
            title="暂无积分明细"
          />

          <el-table v-else :data="logs" style="width: 100%">
            <el-table-column label="时间" width="150">
              <template #default="{ row }">
                <span class="ml-num">{{ dateTimeText(row.createTime) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="变动" width="100" align="right">
              <template #default="{ row }">
                <span class="ml-num change" :class="changeClass(row.changePoints)">
                  {{ changeText(row.changePoints) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="变动后余额" width="120" align="right">
              <template #default="{ row }">
                <span class="ml-num">{{ row.balance ?? '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="业务号" min-width="180">
              <template #default="{ row }">
                <span class="ml-num muted">{{ row.bizNo || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="原因" min-width="150">
              <template #default="{ row }">{{ row.reason || '—' }}</template>
            </el-table-column>
          </el-table>

          <div v-if="total > pageSize" class="pager">
            <el-pagination
              v-model:current-page="page"
              :page-size="pageSize"
              :total="total"
              layout="prev, pager, next"
              size="small"
              @current-change="load"
            />
          </div>
        </section>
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

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
}

h1 {
  margin: 0;
  font-size: var(--ml-fs-xl);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.rules {
  padding: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
  border: 1px solid var(--ml-brand-line);
  border-radius: var(--ml-radius-lg);
  background: linear-gradient(135deg, var(--ml-brand-soft), var(--ml-surface));
}

.rules h2 {
  margin: 0 0 8px;
  font-size: var(--ml-fs-base);
  font-weight: 500;
  color: var(--ml-brand);
}

.rules ul {
  margin: 0;
  padding-left: 18px;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-2);
  line-height: 1.9;
}

.rules strong {
  color: var(--ml-ink);
  font-weight: 500;
}

.summary {
  display: grid;
  grid-template-columns: 1fr 1.4fr;
  gap: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
}

.balance {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: var(--ml-gap-4);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
}

.label {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.num {
  font-size: 34px;
  font-weight: 600;
  color: var(--ml-brand);
  line-height: 1.2;
}

.meta-card {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--ml-gap-3);
  padding: var(--ml-gap-4);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
}

.meta-card > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.k {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.meta-card strong {
  font-size: var(--ml-fs-sm);
  font-weight: 500;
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
  gap: var(--ml-gap-3);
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

.pager {
  display: flex;
  justify-content: center;
  padding: var(--ml-gap-3) var(--ml-gap-4);
  border-top: 1px solid var(--ml-line);
}

.change.up {
  color: var(--ml-success);
}

.change.down {
  color: var(--ml-danger);
}

.muted {
  color: var(--ml-ink-3);
}
</style>
