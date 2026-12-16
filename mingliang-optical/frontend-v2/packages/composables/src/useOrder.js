import { computed } from 'vue'
import { orderHint, paymentSeconds } from '@ml/shared'

/** 订单倒计时与提示语，服务端时间为准。 */
export function useOrder(order, now, activeStatus = 'PENDING_PAY') {
  const orderRef = computed(() => order?.value ?? order)
  return {
    seconds: computed(() => paymentSeconds(orderRef.value, now?.value ?? now)),
    hint: computed(() => orderHint(orderRef.value, now?.value ?? now)),
    canPay: computed(() => orderRef.value?.status === activeStatus &&
      !orderRef.value?.pendingAction && paymentSeconds(orderRef.value, now?.value ?? now) > 0)
  }
}
