import { test } from 'node:test'
import assert from 'node:assert/strict'
import { ref } from 'vue'
import { usePagination, usePermission, usePrescription, useOrder } from '@ml/composables'

test('公共分页状态维护页码、总数与重置', () => {
  const { page, size, total, reset, setTotal } = usePagination({ initialSize: 20 })
  assert.equal(page.value, 1)
  assert.equal(size.value, 20)
  setTotal('35')
  assert.equal(total.value, 35)
  page.value = 3
  reset()
  assert.equal(page.value, 1)
})

test('权限判断兼容数组与响应式角色来源', () => {
  const roles = ref(['SALES', 'STORE_MGR'])
  const { hasAnyRole, can } = usePermission(roles)
  assert.equal(hasAnyRole('STORE_MGR'), true)
  assert.equal(hasAnyRole('SYS_ADMIN'), false)
  assert.equal(can.value.all('SALES', 'STORE_MGR'), true)
  assert.equal(can.value.any('HQ_OPS'), false)
})

test('无处方时统一给出可用性原因', () => {
  const { reason, usable } = usePrescription(null)
  assert.ok(reason.value)
  assert.equal(usable.value, false)
})

test('订单支付判断尊重处理中状态与截止时间', () => {
  const order = ref({ status: 'PENDING_PAY', pendingAction: 'PAY' })
  const { canPay } = useOrder(order, ref(Date.now()))
  assert.equal(canPay.value, false)
  order.value = { status: 'PENDING_PAY', pendingAction: null, payDeadline: '2099-01-01T00:00:00' }
  assert.equal(canPay.value, true)
})
