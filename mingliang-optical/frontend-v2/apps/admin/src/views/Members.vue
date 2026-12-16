<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText } from '@ml/shared'
import { api, session } from '@/session'
import { downloadBlob } from '@ml/api'

const loading = ref(false)
const failed = ref('')
const rows = ref([])
const keyword = ref('')
const stores = ref([])
const exportLoading = ref(false)
const page = ref(1)
const pageSize = 10
const total = ref(0)

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detailFailed = ref('')
const detail = ref(null)
const current = ref(null)
const points = ref([])
const pointsLoading = ref(false)
const pointsFailed = ref('')
const pointsPage = ref(1)
const pointsPageSize = 10
const pointsTotal = ref(0)

const adjustVisible = ref(false)
const adjustSaving = ref(false)
const adjustTarget = ref(null)
const adjustFormRef = ref(null)
const adjustForm = reactive({ change: 100, reason: '' })

const adjustRules = {
  change: [
    {
      validator: (_rule, value, callback) => {
        if (value === null || value === undefined || value === '') {
          callback(new Error('请填写积分变动值'))
          return
        }
        if (!Number.isInteger(Number(value)) || Number(value) === 0) {
          callback(new Error('积分变动必须是非 0 整数，正数增加、负数扣减'))
          return
        }
        callback()
      },
      trigger: 'blur'
    }
  ],
  reason: [{ required: true, message: '请填写调整原因，原因会写入积分流水', trigger: 'blur' }]
}

const memberVisible = ref(false)
const memberSaving = ref(false)
const memberFormRef = ref(null)
const memberForm = reactive({ id: null, phone: '', name: '', level: '普通', storeId: null })

const memberRules = {
  name: [{ required: true, message: '请填写会员姓名', trigger: 'blur' }],
  phone: [
    {
      validator: (_rule, value, callback) => {
        if (memberForm.id) return callback()
        if (!value || !/^1[3-9]\d{9}$/.test(value)) {
          callback(new Error('请填写正确的 11 位手机号'))
          return
        }
        callback()
      },
      trigger: 'blur'
    }
  ]
}

const storeName = (id) => stores.value.find((store) => store.id === id)?.name || (id ? `门店 ${id}` : '—')
const levelType = (level) => {
  if (level === '金卡') return 'warning'
  if (level === '银卡') return 'info'
  return ''
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const data = await api.member.list(keyword.value.trim() || undefined, page.value, pageSize)
    rows.value = data?.list || []
    total.value = data?.total || 0
  } catch (error) {
    failed.value = error?.message || '会员加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

/** 关键字变化后回到第一页再查 */
function search() {
  page.value = 1
  load()
}

async function exportMembers() {
  if (exportLoading.value) return
  exportLoading.value = true
  try {
    const blob = await api.member.exportCsv(keyword.value.trim() || undefined)
    const stamp = new Date().toISOString().slice(0, 19).replace(/[-:T]/g, '')
    downloadBlob(blob, `members-${stamp}.csv`)
  } catch (e) {
    ElMessage.error(e.message || '导出失败')
  } finally {
    exportLoading.value = false
  }
}

async function openDetail(row) {
  current.value = row
  drawerVisible.value = true
  detail.value = null
  detailFailed.value = ''
  points.value = []
  pointsFailed.value = ''
  pointsPage.value = 1
  pointsTotal.value = 0
  detailLoading.value = true
  try {
    detail.value = await api.member.detail(row.id)
  } catch (error) {
    detailFailed.value = error?.message || '会员详情加载失败'
  } finally {
    detailLoading.value = false
  }
  await loadPoints(row.id)
}

/** 只重拉积分流水：抽屉里"重试"应重试对应请求，而不是把详情也重拉一遍 */
async function loadPoints(memberId) {
  if (!memberId) return
  pointsLoading.value = true
  pointsFailed.value = ''
  try {
    const data = await api.member.points(memberId, pointsPage.value, pointsPageSize)
    points.value = data?.list || []
    pointsTotal.value = data?.total || 0
  } catch (error) {
    pointsFailed.value = error?.message || '积分流水加载失败'
    points.value = []
    pointsTotal.value = 0
  } finally {
    pointsLoading.value = false
  }
}

function openAdjust(row) {
  adjustTarget.value = row
  adjustForm.change = 100
  adjustForm.reason = ''
  adjustVisible.value = true
}

async function submitAdjust() {
  // 防重入：validate() 是异步窗口，快速双击会双发调整请求
  if (adjustSaving.value) return
  const form = adjustFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  const change = Number(adjustForm.change)
  adjustSaving.value = true
  try {
    await api.member.adjustPoints(adjustTarget.value.id, change, adjustForm.reason.trim())
    ElMessage.success(`积分已调整：${change > 0 ? '+' : ''}${change}`)
    adjustVisible.value = false
    await load()
    if (drawerVisible.value && current.value?.id === adjustTarget.value?.id) {
      await openDetail(current.value)
    }
  } catch (error) {
    ElMessage.error(error?.message || '积分调整失败')
  } finally {
    adjustSaving.value = false
  }
}

function openMember(row) {
  memberForm.id = row?.id || null
  // 列表返回的手机号是脱敏值；编辑时留空表示不修改。
  memberForm.phone = ''
  memberForm.name = row?.name || ''
  memberForm.level = row?.level || '普通'
  memberForm.storeId = row?.storeId || session.user?.storeId || stores.value[0]?.id || null
  memberVisible.value = true
}

async function submitMember() {
  if (memberSaving.value) return
  const form = memberFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  memberSaving.value = true
  try {
    const payload = {
      phone: memberForm.id ? memberForm.phone.trim() : memberForm.phone.trim(),
      name: memberForm.name.trim(),
      level: memberForm.level,
      storeId: memberForm.storeId
    }
    if (memberForm.id) {
      await api.member.update(memberForm.id, payload)
      ElMessage.success('会员资料已更新')
    } else {
      await api.member.create(payload)
      ElMessage.success('会员已建档')
    }
    memberVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    memberSaving.value = false
  }
}

onMounted(async () => {
  stores.value = (await api.store.list().catch(() => [])) || []
  await load()
})
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-input
          v-model="keyword"
          clearable
          placeholder="按姓名 / 手机号搜索"
          style="width: 190px"
          @keyup.enter="search"
          @clear="search"
        />
        <el-button :loading="loading" type="primary" @click="search">查询</el-button>
        <el-button :loading="exportLoading" @click="exportMembers">导出</el-button>
        <el-button @click="openMember()">新增会员</el-button>
      </div>
    </div>

    <div class="admin-panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <template v-else>
        <el-table
          v-loading="loading"
          :data="rows"
          row-key="id"
          empty-text="没有匹配的会员"
        >
        <el-table-column label="会员" min-width="150">
          <template #default="{ row }">
            <b>{{ row.name || '—' }}</b>
            <div class="admin-sub ml-num">ID {{ row.id }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="phone" label="手机号" width="140">
          <template #default="{ row }">
            <span class="ml-num">{{ row.phone || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="等级" width="90">
          <template #default="{ row }">
            <el-tag :type="levelType(row.level)" size="small">{{ row.level || '普通' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="积分" width="100">
          <template #default="{ row }">
            <b class="ml-num">{{ row.points ?? 0 }}</b>
          </template>
        </el-table-column>
        <el-table-column label="开卡门店" min-width="150">
          <template #default="{ row }">{{ storeName(row.storeId) }}</template>
        </el-table-column>
        <el-table-column label="开卡时间" width="150">
          <template #default="{ row }">{{ dateTimeText(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
            <el-button link size="small" @click="openMember(row)">编辑</el-button>
            <el-button link size="small" @click="openAdjust(row)">调整积分</el-button>
          </template>
        </el-table-column>
        </el-table>
        <div class="pager">
          <el-pagination
            layout="prev, pager, next, total"
            size="small"
            :page-size="pageSize"
            :current-page="page"
            :total="total"
            :disabled="loading"
            @current-change="(p) => { page = p; load() }"
          />
        </div>
      </template>
    </div>

    <el-drawer v-model="drawerVisible" :title="`会员详情 · ${current?.name || ''}`" size="560px">
      <StateBlock v-if="detailLoading" state="loading" />
      <StateBlock v-else-if="detailFailed" state="error" :desc="detailFailed">
        <el-button size="small" @click="openDetail(current)">重试</el-button>
      </StateBlock>
      <template v-else-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="会员 ID"><span class="ml-num">{{ detail.id }}</span></el-descriptions-item>
          <el-descriptions-item label="姓名">{{ detail.name || '—' }}</el-descriptions-item>
          <el-descriptions-item label="手机号"><span class="ml-num">{{ detail.phone || '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="等级">{{ detail.level || '普通' }}</el-descriptions-item>
          <el-descriptions-item label="当前积分"><span class="ml-num">{{ detail.points ?? 0 }}</span></el-descriptions-item>
          <el-descriptions-item label="开卡门店">{{ storeName(detail.storeId) }}</el-descriptions-item>
          <el-descriptions-item label="开卡时间" :span="2">
            {{ dateTimeText(detail.createTime) }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="drawer-actions">
          <el-button type="primary" plain size="small" @click="openAdjust(detail)">人工调整积分</el-button>
        </div>

        <h3 class="drawer-title">积分流水</h3>
        <StateBlock v-if="pointsLoading" state="loading" />
        <StateBlock v-else-if="pointsFailed" state="error" :desc="pointsFailed">
          <el-button size="small" @click="loadPoints(current?.id)">重试</el-button>
        </StateBlock>
        <template v-else>
          <el-table
            :data="points"
            size="small"
            empty-text="暂无积分变动"
            max-height="360"
          >
          <el-table-column label="时间" width="140">
            <template #default="{ row }"><span class="ml-num">{{ dateTimeText(row.createTime) }}</span></template>
          </el-table-column>
          <el-table-column label="变动" width="84">
            <template #default="{ row }">
              <span class="ml-num" :class="row.changePoints > 0 ? 'up' : 'down'">
                {{ row.changePoints > 0 ? '+' : '' }}{{ row.changePoints }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="余额" width="72">
            <template #default="{ row }"><span class="ml-num">{{ row.balance }}</span></template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" min-width="140">
            <template #default="{ row }">{{ row.reason || '—' }}</template>
          </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              layout="prev, pager, next, total"
              size="small"
              :page-size="pointsPageSize"
              :current-page="pointsPage"
              :total="pointsTotal"
              :disabled="pointsLoading"
              @current-change="(p) => { pointsPage = p; loadPoints(current?.id) }"
            />
          </div>
        </template>
      </template>
    </el-drawer>

    <el-dialog
      v-model="memberVisible"
      :title="memberForm.id ? '编辑会员' : '新增会员'"
      width="520px"
      destroy-on-close
    >
      <el-form ref="memberFormRef" :model="memberForm" :rules="memberRules" label-width="90px">
        <el-form-item label="手机号" prop="phone">
          <el-input
            v-model="memberForm.phone"
            maxlength="11"
            :placeholder="memberForm.id ? '留空表示不修改手机号' : '11 位手机号'"
          />
        </el-form-item>
        <el-form-item label="姓名" prop="name">
          <el-input v-model="memberForm.name" maxlength="64" />
        </el-form-item>
        <el-form-item label="会员等级">
          <el-select v-model="memberForm.level" style="width: 100%">
            <el-option label="普通" value="普通" />
            <el-option label="银卡" value="银卡" />
            <el-option label="金卡" value="金卡" />
          </el-select>
        </el-form-item>
        <el-form-item label="开卡门店">
          <el-select v-model="memberForm.storeId" filterable placeholder="选择门店" style="width: 100%">
            <el-option v-for="store in stores" :key="store.id" :label="store.name" :value="store.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="memberVisible = false">取消</el-button>
        <el-button type="primary" :loading="memberSaving" @click="submitMember">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="adjustVisible" title="人工调整积分" width="460px" destroy-on-close>
      <el-alert
        v-if="adjustTarget"
        :closable="false"
        type="warning"
        show-icon
        :title="`调整对象：${adjustTarget.name || adjustTarget.phone || '会员'}（当前 ${adjustTarget.points ?? 0} 分）`"
        description="正数增加、负数扣减；原因会写入积分流水与审计。"
        style="margin-bottom: 14px"
      />
      <el-form ref="adjustFormRef" :model="adjustForm" :rules="adjustRules" label-width="86px">
        <el-form-item label="积分变动" prop="change">
          <el-input-number v-model="adjustForm.change" :step="10" :precision="0" :min="-100000" :max="100000" />
        </el-form-item>
        <el-form-item label="调整原因" prop="reason">
          <el-input
            v-model="adjustForm.reason"
            type="textarea"
            :rows="3"
            maxlength="100"
            show-word-limit
            placeholder="如：线下活动补录、客诉补偿"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="adjustVisible = false">取消</el-button>
        <el-button type="primary" :loading="adjustSaving" @click="submitAdjust">确认调整</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.pager {
  display: flex;
  justify-content: flex-end;
  padding: var(--ml-gap-3) var(--ml-gap-4);
  border-top: 1px solid var(--ml-line);
}

.drawer-actions {
  margin: var(--ml-gap-4) 0;
}

.drawer-title {
  margin: var(--ml-gap-4) 0 var(--ml-gap-2);
  font-size: 15px;
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
}

.up {
  color: var(--ml-success);
}

.down {
  color: var(--ml-danger);
}
</style>
