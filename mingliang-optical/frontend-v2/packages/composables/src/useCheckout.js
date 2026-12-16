import { computed, ref, watch } from 'vue'
import { couponStatus, money, percentText, shanghaiTimestamp } from '@ml/shared'

export function useCheckoutPricing({ member, coupons, now, getItems, unitPrice }) {
  const selectedCouponId = ref(null)
  const pointsToUse = ref(0)

  const memberPoints = computed(() => Number(member.value?.points || 0))

  function round2(value) {
    return Math.round((Number(value) + Number.EPSILON) * 100) / 100
  }

  /** 后端券抵扣用 setScale(2, DOWN)，这里保持一致，避免预览与实付差一分钱 */
  function floor2(value) {
    return Math.floor((Number(value) + Number.EPSILON) * 100) / 100
  }

  /** 商品合计先归一到分，避免 99.99 × 3 这类浮点尾差影响门槛与抵扣计算 */
  const goodsTotal = computed(() => round2(getItems().reduce((sum, item) => sum + unitPrice(item) * item.qty, 0)))

  function couponDiscountOf(coupon) {
    if (!coupon) return 0
    const amount = goodsTotal.value
    let discount =
      coupon.type === 'PERCENT'
        ? amount * Number(coupon.discountValue || 0)
        : Number(coupon.discountValue || 0)
    if (coupon.maxDiscount !== null && coupon.maxDiscount !== undefined) {
      discount = Math.min(discount, Number(coupon.maxDiscount))
    }
    return floor2(Math.min(discount, amount))
  }

  const selectedCoupon = computed(
    () => coupons.value.find((c) => Number(c.id) === Number(selectedCouponId.value)) || null
  )

  const couponDiscount = computed(() => {
    const coupon = selectedCoupon.value
    if (!coupon) return 0
    // 只有未使用且在有效期内、达到门槛的券才会被提交，这里与后端 previewDiscount 口径一致
    const valid =
      coupon.status === 'UNUSED' &&
      shanghaiTimestamp(coupon.expireAt) > now.value &&
      goodsTotal.value >= Number(coupon.thresholdAmount || 0)
    return valid ? couponDiscountOf(coupon) : 0
  })

  const afterCoupon = computed(() => Math.max(round2(goodsTotal.value - couponDiscount.value), 0))

  /**
   * 与后端 OrderService 的积分上限算法保持一致：
   * 单笔最多抵扣（券后金额）的 20%，且必须为 100 的整数倍。
   */
  const maxPointsByAmount = computed(() => Math.floor(afterCoupon.value * 0.2) * 100)
  const maxUsablePoints = computed(() =>
    Math.max(0, Math.min(Math.floor(memberPoints.value / 100) * 100, maxPointsByAmount.value))
  )

  const pointsDiscount = computed(() => round2(pointsToUse.value / 100))
  const payableAmount = computed(() =>
    Math.max(round2(afterCoupon.value - pointsDiscount.value), 0)
  )

  const couponOptions = computed(() =>
    coupons.value.map((c) => {
      const expired = !(shanghaiTimestamp(c.expireAt) > now.value)
      const threshold = Number(c.thresholdAmount || 0)
      const belowThreshold = goodsTotal.value < threshold
      const usable = c.status === 'UNUSED' && !expired && !belowThreshold
      let reason = ''
      if (c.status !== 'UNUSED') {
        reason = couponStatus(c.status)
      } else if (expired) {
        reason = '已过期'
      } else if (belowThreshold) {
        reason = `还差 ${money(round2(threshold - goodsTotal.value))} 达到使用门槛`
      }
      let benefit = ''
      if (c.type === 'PERCENT') {
        const cap =
          c.maxDiscount !== null && c.maxDiscount !== undefined
            ? `，最高减 ${money(c.maxDiscount)}`
            : ''
        benefit = `满 ${money(threshold)} 可用 · ${percentText(1 - Number(c.discountValue || 0))}${cap}`
      } else {
        benefit = `满 ${money(threshold)} 减 ${money(c.discountValue)}`
      }
      return {
        ...c,
        usable,
        reason,
        benefit,
        discount: usable ? couponDiscountOf(c) : 0
      }
    })
  )

  watch(maxUsablePoints, (max) => {
    if (pointsToUse.value > max) pointsToUse.value = max
  })

  watch(selectedCouponId, () => {
    if (pointsToUse.value > maxUsablePoints.value) {
      pointsToUse.value = maxUsablePoints.value
    }
  })

  // 改数量后订单金额可能跌破券门槛：自动取消不可用的已选券，避免提交时才报错
  watch(couponOptions, (list) => {
    if (!selectedCouponId.value) return
    const found = list.find((c) => Number(c.id) === Number(selectedCouponId.value))
    if (!found || !found.usable) selectedCouponId.value = null
  })
  return { memberPoints, goodsTotal, selectedCouponId, pointsToUse, couponDiscount, pointsDiscount, maxUsablePoints, payableAmount, couponOptions }
}
