package com.mingliang.trade.vo;

import com.mingliang.trade.entity.CouponTemplate;
import com.mingliang.trade.entity.MemberCoupon;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record MyCouponVO(
        Long id,
        String couponNo,
        Long templateId,
        String name,
        String type,
        BigDecimal thresholdAmount,
        BigDecimal discountValue,
        BigDecimal maxDiscount,
        String status,
        LocalDateTime expireAt,
        LocalDateTime usedTime,
        String orderNo
) {
    public static MyCouponVO of(MemberCoupon coupon, CouponTemplate template) {
        return new MyCouponVO(
                coupon.getId(),
                coupon.getCouponNo(),
                coupon.getTemplateId(),
                template == null ? "优惠券" : template.getName(),
                template == null ? "FIXED" : template.getType(),
                template == null ? BigDecimal.ZERO : template.getThresholdAmount(),
                template == null ? BigDecimal.ZERO : template.getDiscountValue(),
                template == null ? null : template.getMaxDiscount(),
                coupon.getStatus(),
                coupon.getExpireAt(),
                coupon.getUsedTime(),
                coupon.getOrderNo()
        );
    }
}
