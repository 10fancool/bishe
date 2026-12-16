package com.mingliang.trade.enums;

import com.mingliang.common.exception.BizException;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 订单状态机。
 * 所有状态流转必须走这里，禁止在业务代码里散写 if-else 改状态。
 */
public enum OrderStatus {

    PENDING_AUDIT("待审核"),
    PENDING_PAY("待支付"),
    PENDING_LAB("待加工"),
    LAB("加工中"),
    PENDING_QC("质检/包装"),
    PENDING_PICKUP("待取镜"),
    FINISHED("已完成"),
    /** 已支付订单申请退款/退货，等待门店审核；此时不参与营收统计之外的状态流转 */
    REFUND_REQUESTED("退款审核中"),
    /** 审核通过，整单退款完成，报表必须排除 */
    REFUNDED("已退款"),
    CANCELLED("已取消");

    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = new EnumMap<>(OrderStatus.class);

    static {
        // 只有「未支付」的两个状态允许取消：此时库存是占用态，可以直接释放。
        // 支付之后库存已经实扣，取消需要退款/退库流程，本项目不做，因此不允许。
        ALLOWED.put(PENDING_AUDIT, EnumSet.of(PENDING_PAY, CANCELLED));
        ALLOWED.put(PENDING_PAY, EnumSet.of(PENDING_LAB, CANCELLED));
        ALLOWED.put(PENDING_LAB, EnumSet.of(LAB));
        ALLOWED.put(LAB, EnumSet.of(PENDING_QC));
        ALLOWED.put(PENDING_QC, EnumSet.of(PENDING_PICKUP, LAB));
        ALLOWED.put(PENDING_PICKUP, EnumSet.of(FINISHED));
        ALLOWED.put(FINISHED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED.put(CANCELLED, EnumSet.noneOf(OrderStatus.class));
        // 退款/退货不是履约流转，由 RefundService 校验后写入，避免出现在「下一步」按钮里；
        // 这两个状态本身不允许再走通用推进（REFUND_REQUESTED 必须审核结束）。
        ALLOWED.put(REFUND_REQUESTED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED.put(REFUNDED, EnumSet.noneOf(OrderStatus.class));
    }

    /**
     * 是否允许对当前订单发起退款/退货。
     *
     * 退款：已支付且还没取镜（PENDING_LAB / LAB / PENDING_QC / PENDING_PICKUP）。
     * 退货：只有已完成（FINISHED）才叫退货/售后；未取镜时属于退款。
     * 待审核/待支付没有实收款，不走退款，直接走取消。
     */
    public static boolean canRequestRefund(OrderStatus from, String type) {
        if (from == null) {
            return false;
        }
        if ("RETURN".equals(type)) {
            return from == FINISHED;
        }
        return from == PENDING_LAB || from == LAB
                || from == PENDING_QC || from == PENDING_PICKUP;
    }

    public static boolean canTransit(OrderStatus from, OrderStatus to) {
        return ALLOWED.getOrDefault(from, EnumSet.noneOf(OrderStatus.class)).contains(to);
    }

    public static OrderStatus of(String code) {
        try {
            return OrderStatus.valueOf(code);
        } catch (IllegalArgumentException e) {
            throw new BizException("非法订单状态: " + code);
        }
    }

    /** 当前状态允许流转到的下一个状态，供前端渲染可操作按钮 */
    public static Set<OrderStatus> nextOf(OrderStatus from) {
        return ALLOWED.getOrDefault(from, EnumSet.noneOf(OrderStatus.class));
    }
}
