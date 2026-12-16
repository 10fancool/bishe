package com.mingliang.trade.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.exception.BizException;
import com.mingliang.trade.client.InventoryClient;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderItem;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderItemMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import com.mingliang.trade.service.CompensationQueue.Job;
import com.mingliang.trade.service.CompensationQueue.Type;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDateTime;

/** 库存整批确认成功后才完成本地履约。远程成功、本地回滚时以相同订单号重放。 */
@Service
@RequiredArgsConstructor
public class OrderSettlementService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final OrderMainMapper orders;
    private final OrderItemMapper lines;
    private final OrderEventMapper events;
    private final InventoryClient inventory;
    private final CompensationQueue queue;
    private final LabService labs;
    private final CouponService coupons;
    private final NotifyService notifications;

    void finish(Job job) {
        OrderMain order = orders.lock(job.no());
        boolean paying = job.type() == Type.PAY;
        OrderStatus expected = paying ? OrderStatus.PENDING_PAY : OrderStatus.REFUND_REQUESTED;
        if (order == null || !expected.name().equals(order.getStatus())
                || !job.type().name().equals(order.getPendingAction())) {
            throw new BizException(409, "待处理动作与订单不一致");
        }
        OrderMain patch = paying ? pay(order, job) : refund(order, job);
        orders.change(order, patch);
        OrderEvent event = new OrderEvent();
        event.setOrderNo(job.no());
        event.setFromStatus(order.getStatus());
        event.setToStatus(patch.getStatus());
        event.setOperator(job.data().operator());
        event.setRemark(paying ? "模拟支付成功，完成库存扣减" : "售后审核通过，完成库存回补");
        events.insert(event);
    }

    private OrderMain pay(OrderMain order, Job job) {
        CompensationService.require(inventory.confirmBatch(job.data().stock()));
        String no = job.no();
        int earned = order.getTotalAmount().min(BigDecimal.valueOf(2000)).setScale(0, RoundingMode.DOWN).intValueExact();
        OrderMain update = new OrderMain();
        update.setStatus(OrderStatus.PENDING_LAB.name());
        update.setPayTime(LocalDateTime.now());
        update.setPickupStatus("WAITING");
        update.setPickupCode(pickupCode());
        update.setPointsEarned(earned);
        OrderItem first = lines.selectOne(Wrappers.<OrderItem>lambdaQuery()
                .eq(OrderItem::getOrderNo, no).orderByAsc(OrderItem::getId).last("LIMIT 1"));
        var lab = labs.create(no, order.getStoreId(), order.getMemberId(),
                first.getSkuName(), order.getLensType());
        update.setExpectTime(lab.getExpectTime());
        notifications.push(order.getMemberId(), "支付成功，开始加工",
                "订单 " + no + " 已支付，可在订单详情查看加工进度。", "ORDER", no);
        if (earned > 0) queue.put(no, Type.EARN, order.getMemberId(), earned, null);
        return update;
    }

    private OrderMain refund(OrderMain order, Job job) {
        CompensationService.require(inventory.returnBatch(job.data().stock()));
        String no = job.no();
        labs.cancelForRefund(no);
        coupons.restoreCoupon(order.getMemberCouponId(), order.getMemberId(), no);
        queue.reverseUsed(order);
        if (order.getPointsEarned() != null && order.getPointsEarned() > 0) {
            queue.put(no, Type.REVERSE_EARN, order.getMemberId(), order.getPointsEarned(), null);
        }
        OrderMain update = new OrderMain();
        update.setStatus(OrderStatus.REFUNDED.name());
        notifications.push(order.getMemberId(), "退款已完成",
                "订单 " + no + " 退款金额 ¥" + order.getTotalAmount() + "，积分变动以积分明细为准。", "REFUND", no);
        return update;
    }

    private String pickupCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 6; i++) code.append(chars.charAt(RANDOM.nextInt(chars.length())));
        return code.toString();
    }
}
