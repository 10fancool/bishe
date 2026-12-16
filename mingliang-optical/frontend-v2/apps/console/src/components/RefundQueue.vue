<script setup>
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText, money, refundType } from '@ml/shared'
import { api } from '@/session'

const props = defineProps({ allowed: Boolean, afterReview: Function, onReviewError: Function })
const visible = defineModel({ type: Boolean, default: false })
const refundLoading = ref(false)
const refundError = ref('')
const refundRows = ref([])
const refundTotal = ref(0)
const refundPage = ref(1)
const refundBusy = ref('')
const REFUND_PAGE_SIZE = 10

async function loadRefunds() {
  refundError.value = ''
  refundLoading.value = true
  try {
    const data = await api.order.refundPage({ status: 'PENDING', page: refundPage.value, size: REFUND_PAGE_SIZE })
    refundRows.value = Array.isArray(data) ? data : data?.list || []
    refundTotal.value = Number(data?.total ?? refundRows.value.length)
  } catch (e) {
    refundRows.value = []
    refundError.value = e.message
  } finally {
    refundLoading.value = false
  }
}

function openRefunds() {
  visible.value = true
  refundPage.value = 1
  loadRefunds()
}

async function approveRefund(row) {
  if (refundBusy.value || !props.allowed) return
  refundBusy.value = row.orderNo
  try {
    await ElMessageBox.confirm(
      `确认通过订单 ${row.orderNo} 的${refundType(row.type)}？审核通过后将处理库存与退款，以订单显示已退款为准。`,
      '通过退款申请',
      { type: 'warning', confirmButtonText: '通过', cancelButtonText: '取消' }
    )
  } catch { refundBusy.value = ""; return }
  try {
    await api.order.reviewRefund(row.orderNo, true, '门店审核通过')
    ElMessage.success('审核已通过，请核对订单最终状态，积分可能稍后到账')
    await Promise.all([loadRefunds(), props.afterReview()])
  } catch (e) {
    await props.onReviewError(e)
  } finally {
    refundBusy.value = ''
  }
}

async function rejectRefund(row) {
  if (refundBusy.value || !props.allowed) return
  refundBusy.value = row.orderNo
  let remark = ''
  try {
    const result = await ElMessageBox.prompt('驳回必须说明原因，顾客会收到通知', '驳回退款申请', {
      confirmButtonText: '确认驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：商品无质量问题，已与顾客沟通',
      inputValidator: (value) => (value && value.trim() ? true : '请填写驳回原因')
    })
    remark = result.value.trim()
  } catch { refundBusy.value = ""; return }
  try {
    await api.order.reviewRefund(row.orderNo, false, remark)
    ElMessage.success('已驳回，订单恢复原状态')
    await Promise.all([loadRefunds(), props.afterReview()])
  } catch (e) {
    await props.onReviewError(e)
  } finally {
    refundBusy.value = ''
  }
}

defineExpose({ open: openRefunds, refresh: loadRefunds })
</script>

<template>
  <el-dialog v-model="visible" title="退款 / 退货审核" width="860px">
    <StateBlock v-if="refundLoading" state="loading" />
    <StateBlock v-else-if="refundError" state="error" :desc="refundError"><el-button @click="loadRefunds">重试</el-button></StateBlock>
    <StateBlock v-else-if="!refundRows.length" title="没有待审核的退款/退货申请" desc="顾客在订单详情提交申请后会出现在这里" />
    <template v-else>
      <el-table :data="refundRows" size="small">
        <el-table-column prop="orderNo" label="订单号" min-width="150" />
        <el-table-column label="类型" width="96">
          <template #default="{ row }">
            <el-tag size="small" :type="row.type === 'RETURN' ? 'warning' : 'danger'" effect="light">{{ refundType(row.type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="100" align="right">
          <template #default="{ row }"><span class="ml-num">{{ money(row.amount) }}</span></template>
        </el-table-column>
        <el-table-column label="申请原因" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.reason }}</template>
        </el-table-column>
        <el-table-column label="申请人" width="110">
          <template #default="{ row }">{{ row.requestedByName || '—' }}</template>
        </el-table-column>
        <el-table-column label="申请时间" width="150">
          <template #default="{ row }"><span class="ml-num">{{ dateTimeText(row.createTime) }}</span></template>
        </el-table-column>
        <el-table-column label="处理" width="130" fixed="right">
          <template #default="{ row }">
            <el-button link size="small" type="primary" :loading="refundBusy === row.orderNo" @click="approveRefund(row)">通过</el-button>
            <el-button link size="small" type="danger" :disabled="Boolean(refundBusy)" @click="rejectRefund(row)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="panel-foot">
        <el-pagination v-model:current-page="refundPage" layout="prev, pager, next, total" :page-size="REFUND_PAGE_SIZE" :total="refundTotal" size="small" @current-change="loadRefunds" />
      </div>
    </template>
  </el-dialog>
</template>
