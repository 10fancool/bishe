<script setup>
/**
 * 镜架调修工单：门店受理镜架变形、螺丝松动、鼻托更换等售后事项。
 *
 * 后端已按登录角色收口：
 * - 店员/店长/总部/管理员可代客建单，店长与店员按门店隔离；
 * - 员工代客建单必须填写委托依据，顾客本人提交则自动记录；
 * - 状态流转只允许 PENDING → PROCESSING/DONE/REJECTED、PROCESSING → DONE/REJECTED。
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import ConsoleShell from '@/components/ConsoleShell.vue'
import { dateTimeText } from '@ml/shared'
import { api, hasAnyRole, session } from '@/session'

const STATUS_META = {
  PENDING: { label: '待受理', type: 'warning' },
  PROCESSING: { label: '处理中', type: 'primary' },
  DONE: { label: '已完成', type: 'success' },
  REJECTED: { label: '未受理', type: 'danger' }
}

const TYPE_OPTIONS = ['镜架变形', '螺丝松动', '鼻托更换', '镜片崩边', '其他']

const canOperate = computed(() => hasAnyRole(['SALES', 'STORE_MGR', 'HQ_OPS', 'SYS_ADMIN']))
const isHQ = computed(() => hasAnyRole(['HQ_OPS', 'SYS_ADMIN']))

const loading = ref(false)
const failed = ref('')
const rows = ref([])
const statusFilter = ref('')
const stores = ref([])
const page = ref(1)
const PAGE_SIZE = 20
const total = ref(0)

const memberOptions = ref([])
const memberLoading = ref(false)

const createVisible = ref(false)
const createSaving = ref(false)
const createForm = reactive({
  storeId: session.user?.storeId || null,
  memberId: null,
  orderNo: '',
  type: TYPE_OPTIONS[0],
  description: '',
  delegationReason: ''
})

const handleVisible = ref(false)
const handleSaving = ref(false)
const handleTarget = ref(null)
const handleForm = reactive({ status: '', handler: '', reply: '' })

const storeName = (id) => stores.value.find((store) => Number(store.id) === Number(id))?.name || (id ? `门店 ${id}` : '总部 / 全部门店')
const statusMeta = (code) => STATUS_META[code] || { label: code || '—', type: 'info' }

function nextStatuses(row) {
  if (row?.status === 'PENDING') return ['PROCESSING', 'DONE', 'REJECTED']
  if (row?.status === 'PROCESSING') return ['DONE', 'REJECTED']
  return []
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const data = await api.repair.list({
      status: statusFilter.value || undefined,
      page: page.value,
      size: PAGE_SIZE
    })
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total || rows.value.length)
  } catch (error) {
    failed.value = error?.message || '调修工单加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

async function loadStores() {
  try {
    // 游客态门店接口对所有岗位开放，避免店员账号因无后台门店权限而只能看到「门店 1」
    stores.value = (await api.publicStore.stores()) || []
  } catch {
    stores.value = []
  }
}

async function searchMembers(query) {
  const keyword = String(query || '').trim()
  if (!keyword) {
    memberOptions.value = []
    return
  }
  memberLoading.value = true
  try {
    memberOptions.value = (await api.member.list(keyword)) || []
  } catch {
    memberOptions.value = []
  } finally {
    memberLoading.value = false
  }
}

function openCreate() {
  createForm.storeId = session.user?.storeId || null
  createForm.memberId = null
  createForm.orderNo = ''
  createForm.type = TYPE_OPTIONS[0]
  createForm.description = ''
  createForm.delegationReason = ''
  memberOptions.value = []
  createVisible.value = true
}

async function submitCreate() {
  if (createSaving.value) return
  if (!createForm.storeId) {
    ElMessage.warning('请选择调修门店')
    return
  }
  if (!createForm.memberId) {
    ElMessage.warning('请先搜索并选择会员')
    return
  }
  if (!createForm.type) {
    ElMessage.warning('请选择调修问题')
    return
  }
  if (!createForm.description.trim()) {
    ElMessage.warning('请描述具体问题')
    return
  }
  if (!createForm.delegationReason.trim()) {
    ElMessage.warning('员工代客建单必须填写委托依据')
    return
  }
  createSaving.value = true
  try {
    const created = await api.repair.create({
      storeId: createForm.storeId,
      memberId: createForm.memberId,
      orderNo: createForm.orderNo.trim() || null,
      type: createForm.type,
      description: createForm.description.trim(),
      delegationReason: createForm.delegationReason.trim()
    })
    ElMessage.success(`调修工单 ${created?.repairNo || ''} 已提交`)
    createVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '提交失败')
  } finally {
    createSaving.value = false
  }
}

function openHandle(row) {
  const options = nextStatuses(row)
  if (!options.length) return
  handleTarget.value = row
  handleForm.status = options[0]
  handleForm.handler = session.user?.realName || session.user?.username || ''
  handleForm.reply = ''
  handleVisible.value = true
}

async function submitHandle() {
  if (handleSaving.value) return
  if (!handleForm.status) {
    ElMessage.warning('请选择目标状态')
    return
  }
  if (handleForm.status === 'REJECTED' && !handleForm.reply.trim()) {
    ElMessage.warning('未受理时请填写原因，便于顾客理解')
    return
  }
  handleSaving.value = true
  try {
    await api.repair.handle(
      handleTarget.value.id,
      handleForm.status,
      handleForm.handler.trim() || undefined,
      handleForm.reply.trim() || undefined
    )
    ElMessage.success('工单状态已更新，并已通知顾客')
    handleVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '处理失败')
  } finally {
    handleSaving.value = false
  }
}

onMounted(() => {
  load()
  loadStores()
})
</script>

<template>
  <ConsoleShell title="镜架调修">
    <template #actions>
      <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width: 140px" @change="load">
        <el-option v-for="(meta, code) in STATUS_META" :key="code" :label="meta.label" :value="code" />
      </el-select>
      <el-button :loading="loading" @click="load">刷新</el-button>
      <el-button v-if="canOperate" type="primary" @click="openCreate">新建工单</el-button>
    </template>

    <p class="tip">
      顾客镜架变形、螺丝松动、鼻托更换等售后问题在本页登记；受理进度会通过站内消息通知顾客。
    </p>

    <section class="panel">
      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>
      <StateBlock v-else-if="rows.length === 0" title="暂无调修工单" desc="顾客送修或员工代客登记后会出现在这里" />
      <el-table v-else :data="rows" row-key="id" size="small">
        <el-table-column prop="repairNo" label="工单号" min-width="150" />
        <el-table-column label="会员" width="110">
          <template #default="{ row }">会员 #{{ row.memberId }}</template>
        </el-table-column>
        <el-table-column label="门店" width="130">
          <template #default="{ row }">{{ storeName(row.storeId) }}</template>
        </el-table-column>
        <el-table-column prop="type" label="问题类型" width="110" />
        <el-table-column prop="description" label="问题描述" min-width="200" show-overflow-tooltip />
        <el-table-column label="关联订单" min-width="140">
          <template #default="{ row }">{{ row.orderNo || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="statusMeta(row.status).type">{{ statusMeta(row.status).label }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="经办 / 处理人" min-width="140">
          <template #default="{ row }">
            <div>{{ row.operatorName || '—' }}</div>
            <div v-if="row.handler" class="sub">处理：{{ row.handler }}</div>
          </template>
        </el-table-column>
        <el-table-column label="处理说明" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.reply || '—' }}</template>
        </el-table-column>
        <el-table-column label="提交时间" width="140">
          <template #default="{ row }"><span class="ml-num">{{ dateTimeText(row.createTime) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="canOperate && nextStatuses(row).length"
              link
              type="primary"
              size="small"
              @click="openHandle(row)"
            >
              处理
            </el-button>
            <span v-else class="sub">—</span>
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
    </section>

    <el-dialog v-model="createVisible" title="新建调修工单" width="560px" destroy-on-close>
      <el-form label-width="92px">
        <el-form-item label="会员" required>
          <el-select
            v-model="createForm.memberId"
            filterable
            remote
            clearable
            :remote-method="searchMembers"
            :loading="memberLoading"
            placeholder="输入姓名或手机号搜索会员"
            style="width: 100%"
          >
            <el-option
              v-for="member in memberOptions"
              :key="member.id"
              :label="`${member.name} · ${member.phone || ''}`"
              :value="member.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="调修门店" required>
          <el-select v-if="isHQ" v-model="createForm.storeId" placeholder="选择门店" style="width: 100%">
            <el-option v-for="store in stores" :key="store.id" :label="store.name" :value="store.id" />
          </el-select>
          <span v-else>{{ storeName(createForm.storeId) }}</span>
        </el-form-item>
        <el-form-item label="问题类型" required>
          <el-select v-model="createForm.type" style="width: 100%">
            <el-option v-for="type in TYPE_OPTIONS" :key="type" :label="type" :value="type" />
          </el-select>
        </el-form-item>
        <el-form-item label="问题描述" required>
          <el-input
            v-model="createForm.description"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="例如：左腿铰链松动，佩戴时镜架左右不平"
          />
        </el-form-item>
        <el-form-item label="关联订单">
          <el-input v-model="createForm.orderNo" placeholder="选填，填写本会员的历史订单号可关联配镜记录" />
        </el-form-item>
        <el-form-item label="委托依据" required>
          <el-input
            v-model="createForm.delegationReason"
            type="textarea"
            :rows="2"
            maxlength="200"
            show-word-limit
            placeholder="例如：会员到店送修，店员王芳代客登记"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="createSaving" @click="submitCreate">提交工单</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="handleVisible" title="处理调修工单" width="500px" destroy-on-close>
      <el-alert
        v-if="handleTarget"
        :closable="false"
        type="info"
        show-icon
        :title="`工单 ${handleTarget.repairNo} · ${handleTarget.type}`"
        :description="handleTarget.description"
        style="margin-bottom: 14px"
      />
      <el-form label-width="92px">
        <el-form-item label="目标状态" required>
          <el-select v-model="handleForm.status" style="width: 100%">
            <el-option
              v-for="status in nextStatuses(handleTarget || {})"
              :key="status"
              :label="statusMeta(status).label"
              :value="status"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="处理人">
          <el-input v-model="handleForm.handler" maxlength="64" placeholder="默认当前登录账号" />
        </el-form-item>
        <el-form-item :label="handleForm.status === 'REJECTED' ? '未受理原因' : '处理说明'" :required="handleForm.status === 'REJECTED'">
          <el-input
            v-model="handleForm.reply"
            type="textarea"
            :rows="3"
            maxlength="300"
            show-word-limit
            placeholder="会通过站内消息发送给顾客"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleVisible = false">取消</el-button>
        <el-button type="primary" :loading="handleSaving" @click="submitHandle">确认更新</el-button>
      </template>
    </el-dialog>
  </ConsoleShell>
</template>

<style scoped>
.tip {
  margin: 0 0 var(--ml-gap-3);
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
  line-height: 1.6;
}

.sub {
  margin-top: 2px;
  font-size: 11px;
  color: var(--ml-ink-3);
}
</style>
