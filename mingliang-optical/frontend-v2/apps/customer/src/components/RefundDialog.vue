<script setup>
/**
 * 顾客申请退款 / 退货。
 *
 * 类型由订单状态决定：已支付未取镜只能申请退款，已完成只能申请退货/售后。
 * 提交后订单进入「退款审核中」，同单只能有一条待审核申请（后端唯一键兜底）。
 */
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { money } from '@ml/shared'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  api: { type: Object, required: true },
  order: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'submitted'])

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value)
})

const saving = ref(false)
const reason = ref('')
const type = ref('REFUND')

const isReturn = computed(() => props.order?.status === 'FINISHED')
const title = computed(() => (isReturn.value ? '申请退货 / 售后' : '申请退款'))

watch(() => props.modelValue, (open) => {
  if (open) {
    type.value = isReturn.value ? 'RETURN' : 'REFUND'
    reason.value = ''
  }
})

async function submit() {
  if (saving.value || !props.order) return
  if (!reason.value.trim()) {
    ElMessage.warning('请填写原因，门店审核时需要')
    return
  }
  saving.value = true
  try {
    await props.api.order.requestRefund(props.order.orderNo, {
      type: type.value,
      reason: reason.value.trim()
    })
    ElMessage.success('申请已提交，门店审核后会通知结果')
    visible.value = false
    emit('submitted')
  } catch (e) {
    if (e.accepted) ElMessage.info(e.message)
    else ElMessage.error(e.message)
    if (e.code === 409 || e.accepted) emit('submitted')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="min(480px, 94vw)" destroy-on-close>
    <div v-if="order" class="summary">
      <div class="summary-title">{{ order.orderNo }}</div>
      <div class="summary-meta">
        订单金额 <span class="ml-num">{{ money(order.totalAmount) }}</span>
        · {{ isReturn ? '退货通过后按整单金额退款' : '审核通过后按整单金额退款' }}
      </div>
    </div>

    <el-form label-position="top">
      <el-form-item v-if="!isReturn" label="申请类型">
        <el-radio-group v-model="type">
          <el-radio value="REFUND">退款</el-radio>
        </el-radio-group>
        <p class="field-help">还没取镜的订单走退款；已完成订单才需要走退货/售后。</p>
      </el-form-item>
      <el-form-item v-else label="申请类型">
        <el-radio-group v-model="type">
          <el-radio value="RETURN">退货 / 售后</el-radio>
        </el-radio-group>
        <p class="field-help">退货由门店确认后回补库存，并按规则处理优惠券与积分。</p>
      </el-form-item>

      <el-form-item label="申请原因">
        <el-input
          v-model="reason"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="请说明退款/退货原因，例如：镜片度数与验光单不符、加工尺寸不合适"
        />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">提交申请</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.summary {
  margin-bottom: 16px;
  padding: 12px;
  border-radius: 10px;
  background: var(--ml-surface-2);
}
.summary-title {
  font-size: 13px;
  font-weight: 600;
}
.summary-meta {
  margin-top: 5px;
  color: var(--ml-ink-3);
  font-size: 12px;
}
.field-help {
  margin: 7px 0 0;
  color: var(--ml-ink-3);
  font-size: 12px;
  line-height: 1.6;
}
</style>
