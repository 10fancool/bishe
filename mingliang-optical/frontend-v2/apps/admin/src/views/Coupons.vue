<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { couponType, dateTimeText, money, percentText, todayText } from '@ml/shared'
import { api } from '@/session'

const loading = ref(false)
const failed = ref('')
const rows = ref([])
const page = ref(1)
const pageSize = 20
const total = ref(0)
/** 行内启停去重：按模板 id 记录进行中的请求 */
const pending = ref(new Set())
const isPending = (id) => id != null && pending.value.has(id)

const createVisible = ref(false)
const createSaving = ref(false)
const createFormRef = ref(null)
const createForm = reactive(emptyForm())

const rules = {
  name: [{ required: true, message: '请填写券名称', trigger: 'blur' }],
  type: [{ required: true, message: '请选择券类型', trigger: 'change' }],
  thresholdAmount: [{ required: true, message: '请填写使用门槛', trigger: 'blur' }],
  discountValue: [{ required: true, message: '请填写优惠值', trigger: 'blur' }],
  totalCount: [{ required: true, message: '请填写发放总量', trigger: 'blur' }],
  perMemberLimit: [{ required: true, message: '请填写每人限领', trigger: 'blur' }],
  validRange: [{ required: true, message: '请选择有效期', trigger: 'change' }]
}

function emptyForm() {
  return {
    name: '',
    type: 'FIXED',
    thresholdAmount: 0,
    discountValue: 10,
    maxDiscount: null,
    totalCount: 100,
    perMemberLimit: 1,
    validRange: [todayText(), todayText(30)]
  }
}

const isPercent = () => createForm.type === 'PERCENT'

// 券类型切换时同步优惠值口径：满减填金额，折扣填「让利比例」（0.10 = 九折）
watch(
  () => createForm.type,
  (type) => {
    createForm.discountValue = type === 'PERCENT' ? 0.1 : 10
  }
)

// 后端比例券的 discountValue 是「让利比例」：0.10 = 减 10% = 九折，
// 与顾客端一致，折数用 percentText(1 - discountValue) 展示
const discountText = (row) => {
  if (row.type === 'PERCENT') {
    const max = row.maxDiscount != null ? `（最高减 ${money(row.maxDiscount)}）` : ''
    return `${percentText(1 - Number(row.discountValue || 0))}${max}`
  }
  return money(row.discountValue)
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const data = await api.coupon.templates(page.value, pageSize)
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total || rows.value.length)
  } catch (error) {
    failed.value = error?.message || '优惠券模板加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(createForm, emptyForm())
  createVisible.value = true
}

async function submitCreate() {
  if (createSaving.value) return
  const form = createFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  if (!Array.isArray(createForm.validRange) || createForm.validRange.length !== 2) {
    ElMessage.warning('请选择有效期')
    return
  }
  createSaving.value = true
  try {
    await api.coupon.createTemplate({
      name: createForm.name.trim(),
      type: createForm.type,
      thresholdAmount: Number(createForm.thresholdAmount),
      discountValue: Number(createForm.discountValue),
      maxDiscount: isPercent() && createForm.maxDiscount != null ? Number(createForm.maxDiscount) : null,
      validFrom: `${createForm.validRange[0]} 00:00:00`,
      validTo: `${createForm.validRange[1]} 23:59:59`,
      totalCount: Number(createForm.totalCount),
      perMemberLimit: Number(createForm.perMemberLimit)
    })
    ElMessage.success('优惠券模板已创建')
    createVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '创建失败')
  } finally {
    createSaving.value = false
  }
}

async function toggle(row) {
  if (!row || isPending(row.id)) return
  const next = row.status === 1 ? 0 : 1
  pending.value.add(row.id)
  try {
    await ElMessageBox.confirm(
      `确认${next === 1 ? '启用' : '停用'}「${row.name}」？${next === 0 ? '停用后顾客端不可再领取。' : ''}`,
      next === 1 ? '启用模板' : '停用模板',
      { type: 'warning' }
    )
  } catch {
    pending.value.delete(row.id)
    return
  }
  try {
    await api.coupon.toggleTemplate(row.id, next)
    ElMessage.success(next === 1 ? '模板已启用' : '模板已停用')
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  } finally {
    pending.value.delete(row.id)
  }
}

onMounted(load)
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" @click="openCreate">新建模板</el-button>
      </div>
    </div>

    <div class="admin-panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <el-table
        v-else
        v-loading="loading"
        :data="rows"
        row-key="id"
        empty-text="暂无优惠券模板"
      >
        <el-table-column label="模板" min-width="190">
          <template #default="{ row }">
            <b>{{ row.name }}</b>
            <div class="admin-sub ml-num">{{ row.code || `#${row.id}` }}</div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="96">
          <template #default="{ row }">{{ couponType(row.type) }}</template>
        </el-table-column>
        <el-table-column label="使用门槛" width="110">
          <template #default="{ row }">
            <span class="ml-num">{{ money(row.thresholdAmount) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="优惠" width="180">
          <template #default="{ row }"><span class="ml-num">{{ discountText(row) }}</span></template>
        </el-table-column>
        <el-table-column label="有效期" width="200">
          <template #default="{ row }">
            <span class="ml-num">{{ dateTimeText(row.validFrom) }} ~ {{ dateTimeText(row.validTo) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="已发 / 总量" width="118">
          <template #default="{ row }">
            <span class="ml-num">{{ row.issuedCount ?? 0 }} / {{ row.totalCount ?? 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="每人限领" width="90">
          <template #default="{ row }"><span class="ml-num">{{ row.perMemberLimit ?? 1 }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="88">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="96" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              :type="row.status === 1 ? 'danger' : 'success'"
              size="small"
              :loading="isPending(row.id)"
              @click="toggle(row)"
            >
              {{ row.status === 1 ? '停用' : '启用' }}
            </el-button>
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
    </div>

    <el-dialog v-model="createVisible" title="新建优惠券模板" width="540px" destroy-on-close>
      <el-form ref="createFormRef" :model="createForm" :rules="rules" label-width="96px">
        <el-form-item label="券名称" prop="name">
          <el-input v-model="createForm.name" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item label="类型" prop="type">
          <el-radio-group v-model="createForm.type">
            <el-radio value="FIXED">满减券</el-radio>
            <el-radio value="PERCENT">折扣券</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="使用门槛" prop="thresholdAmount">
          <el-input-number v-model="createForm.thresholdAmount" :min="0" :precision="2" :step="50" />
          <span class="unit">元</span>
        </el-form-item>
        <el-form-item label="优惠值" prop="discountValue">
          <el-input-number
            v-model="createForm.discountValue"
            :min="0.01"
            :max="isPercent() ? 0.99 : 99999"
            :precision="2"
            :step="isPercent() ? 0.05 : 10"
          />
          <span class="unit">{{ isPercent() ? '比例 · 0.1 = 9 折' : '元' }}</span>
        </el-form-item>
        <el-form-item v-if="isPercent()" label="最高优惠">
          <el-input-number v-model="createForm.maxDiscount" :min="0.01" :precision="2" :step="10" />
          <span class="unit">元 · 留空不封顶</span>
        </el-form-item>
        <el-form-item label="有效期" prop="validRange">
          <el-date-picker
            v-model="createForm.validRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="发放总量" prop="totalCount">
          <el-input-number v-model="createForm.totalCount" :min="1" :max="100000" :precision="0" />
        </el-form-item>
        <el-form-item label="每人限领" prop="perMemberLimit">
          <el-input-number v-model="createForm.perMemberLimit" :min="1" :max="10" :precision="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="createSaving" @click="submitCreate">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.unit {
  margin-left: 8px;
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: var(--ml-gap-3) var(--ml-gap-4);
}
</style>
