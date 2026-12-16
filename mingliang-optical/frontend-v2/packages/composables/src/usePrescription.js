import { computed } from 'vue'
import { rxBlockReason } from '@ml/shared'

/** 统一处方可用性判断：页面只展示结果，下单和支付仍由服务端复核。 */
export function usePrescription(record, fallback = '缺少有效验光处方') {
  const reason = computed(() => {
    const value = record?.value ?? record
    return rxBlockReason(value) || (value ? '' : fallback)
  })
  return { reason, usable: computed(() => !reason.value) }
}
