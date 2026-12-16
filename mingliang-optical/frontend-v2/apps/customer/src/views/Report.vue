<script setup>
import { computed, onMounted, ref } from 'vue'
import TopBar from '@/components/TopBar.vue'
import AgentDrawer from '@/components/AgentDrawer.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import RxTrendChart from '@ml/ui/components/RxTrendChart.vue'
import { ElMessage } from 'element-plus'
import { api, session } from '@/session'

const rx = ref(null)
const history = ref([])
const eye = ref('od')
const shareVisible = ref(false)
const shareLoading = ref(false)
const share = ref(null)
const loading = ref(true)
const failed = ref('')
const agentVisible = ref(false)

const reviewText = computed(() => {
  if (rx.value?.superseded) return '已更正，保留原记录'
  switch (rx.value?.reviewStatus) {
    case 'APPROVED':
      return '已复核通过'
    case 'PENDING':
      return '等待店长复核'
    case 'REJECTED':
      return '已驳回，需重新验光'
    default:
      return '无需复核'
  }
})

/** 等效球镜：向顾客解释「度数整体水平」用，不替代验光师判断 */
function se(sph, cyl) {
  if (sph === null || sph === undefined) return '—'
  const v = Number(sph) + Number(cyl || 0) / 2
  return v.toFixed(2)
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const records = await api.optometry.mine() || []
    history.value = records.slice().sort((a, b) => String(b.examDate).localeCompare(String(a.examDate)) || b.id - a.id)
    rx.value = history.value.find(r => !r.superseded) || history.value[0] || null
  } catch (e) {
    failed.value = e.message
    rx.value = null
  } finally {
    loading.value = false
  }
}

async function createShare() {
  if (!rx.value?.id || shareLoading.value || rx.value.superseded) return
  shareLoading.value = true
  try {
    share.value = await api.optometry.createShare(rx.value.id)
    shareVisible.value = true
  } catch (e) { ElMessage.error(e.message) } finally { shareLoading.value = false }
}
async function copyShareCode() {
  if (!share.value?.code) return
  try { await navigator.clipboard.writeText(share.value.code); ElMessage.success('调阅码已复制') } catch { ElMessage.info(`请手动复制：${share.value.code}`) }
}

onMounted(load)
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />
    <div class="wrap">
      <div class="head">
        <div>
          <h1>验光报告</h1>
        </div>
        <div class="head-actions">
          <el-button v-if="rx && !rx.superseded && !rx.formStatus?.includes('DRAFT')" :loading="shareLoading" @click="createShare">跨店调阅</el-button>
          <el-button v-if="session.authed" type="primary" plain @click="agentVisible = true">问配镜顾问</el-button>
        </div>
      </div>

      <StateBlock v-if="!session.authed" title="登录后查看报告" desc="处方属于敏感健康信息，仅本人可见">
        <RouterLink to="/login"><el-button size="small" type="primary">去登录</el-button></RouterLink>
      </StateBlock>

      <StateBlock v-else-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" title="验光报告读取失败" :desc="failed">
        <el-button @click="load">重试</el-button>
        <RouterLink to="/booking"><el-button size="small">预约验光</el-button></RouterLink>
      </StateBlock>

      <StateBlock v-else-if="!rx" title="暂无验光报告" desc="到店验光后可在这里查看处方。">
        <RouterLink to="/booking"><el-button size="small">预约验光</el-button></RouterLink>
      </StateBlock>
      <template v-else>
        <section class="panel">
          <div class="panel-head">
            <h2>处方信息</h2>
            <span class="badge" :class="rx.reviewStatus === 'PENDING' ? 'warn' : rx.reviewStatus === 'REJECTED' ? 'danger' : 'ok'">{{ reviewText }}</span>
          </div>
          <div class="grid">
            <div><span class="k">处方号</span><strong class="ml-num">{{ rx.recordNo }}</strong></div>
            <div><span class="k">验光日期</span><strong class="ml-num">{{ rx.examDate }}</strong></div>
            <div><span class="k">有效期至</span><strong class="ml-num">{{ rx.validUntil || '—' }}</strong></div>
            <div><span class="k">验光方式</span><strong>{{ rx.examType || '—' }}</strong></div>
          </div>
          <p v-if="rx.fittingFlag" class="flag">{{ rx.fittingFlag }}</p>
        </section>

        <section class="panel">
          <div class="panel-head"><h2>屈光参数</h2></div>
          <table class="rx-table">
            <thead>
              <tr>
                <th></th>
                <th>球镜 SPH</th>
                <th>柱镜 CYL</th>
                <th>轴位 AXIS</th>
                <th>矫正视力</th>
                <th>等效球镜 SE</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td class="eye">右眼 OD</td>
                <td class="ml-num">{{ rx.odSph ?? '—' }}</td>
                <td class="ml-num">{{ rx.odCyl ?? '—' }}</td>
                <td class="ml-num">{{ rx.odAxis ?? '—' }}</td>
                <td>{{ rx.odVa || '—' }}</td>
                <td class="ml-num">{{ se(rx.odSph, rx.odCyl) }}</td>
              </tr>
              <tr>
                <td class="eye">左眼 OS</td>
                <td class="ml-num">{{ rx.osSph ?? '—' }}</td>
                <td class="ml-num">{{ rx.osCyl ?? '—' }}</td>
                <td class="ml-num">{{ rx.osAxis ?? '—' }}</td>
                <td>{{ rx.osVa || '—' }}</td>
                <td class="ml-num">{{ se(rx.osSph, rx.osCyl) }}</td>
              </tr>
            </tbody>
          </table>

          <div class="grid two">
            <div><span class="k">双眼瞳距</span><strong class="ml-num">{{ rx.pd ?? '—' }} mm</strong></div>
            <div>
              <span class="k">单眼瞳距</span>
              <strong class="ml-num">
                {{ rx.pdOd ?? '—' }} / {{ rx.pdOs ?? '—' }} mm
              </strong>
            </div>
            <div><span class="k">瞳高</span><strong class="ml-num">{{ rx.phOd ?? '—' }} / {{ rx.phOs ?? '—' }} mm</strong></div>
            <div><span class="k">加光 ADD</span><strong class="ml-num">{{ rx.odAdd ?? '—' }}</strong></div>
          </div>
        </section>

        <section class="panel">
          <div class="panel-head">
            <div><h2>屈光变化趋势</h2><p class="chart-sub">等效球镜 SE</p></div>
            <el-radio-group v-model="eye" size="small"><el-radio-button value="od">右眼 OD</el-radio-button><el-radio-button value="os">左眼 OS</el-radio-button></el-radio-group>
          </div>
          <RxTrendChart :records="history" :eye="eye" />
        </section>

        <section v-if="history.length > 1" class="panel">
          <div class="panel-head"><h2>历次验光</h2></div>
          <el-table :data="history" size="small">
            <el-table-column prop="examDate" label="验光日期" width="110" />
            <el-table-column prop="recordNo" label="处方号" min-width="155" />
            <el-table-column label="版本" width="96"><template #default="{ row }">{{ row.superseded ? "已更正" : row.supersedesId ? "更正版" : "原始记录" }}</template></el-table-column>
            <el-table-column width="74" fixed="right"><template #default="{ row }"><el-button link type="primary" :disabled="rx.id === row.id" @click="rx = row">{{ rx.id === row.id ? "当前" : "查看" }}</el-button></template></el-table-column>
          </el-table>
        </section>
        <p class="tip">
          处方仅本人与授权岗位可见；如有疑问请到店复核，勿自行按此配镜。
        </p>
      </template>
    </div>

    <AgentDrawer v-model="agentVisible" :record-id="rx?.id" preset="按我的处方，该选什么折射率？大概几天能取？" />
    <el-dialog v-model="shareVisible" title="跨店处方调阅" width="420px">
      <template v-if="share"><p class="share-desc">出示给目标门店员工。单次授权，30 分钟内有效；对方仅可只读查看。</p><button class="share-code" @click="copyShareCode">{{ share.code }}<span>点击复制</span></button><p class="share-expire">有效期至 <span class="ml-num">{{ String(share.expiresAt).replace('T', ' ') }}</span></p></template>
      <template #footer><el-button type="primary" @click="shareVisible = false">我知道了</el-button></template>
    </el-dialog>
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

.panel {
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  padding: var(--ml-gap-4);
  margin-bottom: var(--ml-gap-4);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--ml-gap-3);
}

.panel-head h2 {
  margin: 0;
  font-size: var(--ml-fs-base);
  font-weight: 500;
}

.badge {
  font-size: var(--ml-fs-xs);
  padding: 3px 10px;
  border-radius: var(--ml-radius-pill);
}

.badge.ok {
  background: var(--ml-success-soft);
  color: var(--ml-success);
}

.badge.warn {
  background: var(--ml-warning-soft);
  color: var(--ml-warning);
}

.badge.danger {
  background: var(--ml-danger-soft);
  color: var(--ml-danger);
}

.grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--ml-gap-3);
}

.grid.two {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  margin-top: var(--ml-gap-4);
}

.grid > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  background: var(--ml-surface-2);
  border-radius: var(--ml-radius);
}

.k {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.grid strong {
  font-size: var(--ml-fs-sm);
  font-weight: 500;
}

.rx-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--ml-fs-sm);
}

.rx-table th {
  text-align: left;
  font-weight: 400;
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
  padding: 8px 10px;
  background: var(--ml-surface-2);
}

.rx-table td {
  padding: 10px;
  border-bottom: 1px solid var(--ml-line);
}

.rx-table tr:last-child td {
  border-bottom: none;
}

.eye {
  color: var(--ml-ink-2);
  font-weight: 500;
}

.flag {
  margin: var(--ml-gap-3) 0 0;
  padding: 10px 12px;
  border-radius: var(--ml-radius);
  background: var(--ml-warning-soft);
  color: var(--ml-warning);
  font-size: var(--ml-fs-sm);
}

.tip {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
  line-height: 1.7;
}
.head-actions { display: flex; gap: 8px; }
.chart-sub { margin: 5px 0 0; color: var(--ml-ink-3); font-size: 12px; }
.share-desc { margin: 0 0 18px; color: var(--ml-ink-2); font-size: 13px; line-height: 1.8; }
.share-code { width: 100%; padding: 18px; border: 1px dashed var(--ml-brand-line); border-radius: 12px; background: var(--ml-brand-soft); color: var(--ml-brand); font-family: var(--ml-font-num); font-size: 30px; font-weight: 600; letter-spacing: .14em; cursor: pointer; }
.share-code span { display: block; margin-top: 7px; color: var(--ml-ink-3); font-family: var(--ml-font); font-size: 12px; font-weight: 400; letter-spacing: 0; }
.share-expire { margin: 12px 0 0; color: var(--ml-ink-3); font-size: 12px; text-align: center; }
</style>
