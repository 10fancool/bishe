package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.trade.dto.StockBatchRequest;
import com.mingliang.trade.entity.OrderAudit;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.OrderAuditMapper;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** 审核、收款、取消和取镜。查询、创建、异步结算及定时扫描由独立服务承担。 */
@Service
@RequiredArgsConstructor
public class OrderService {
    private final OrderMainMapper orderMainMapper;
    private final OrderEventMapper orderEventMapper;
    private final OrderAuditMapper orderAuditMapper;
    private final OrderQueryService queries;
    private final PrescriptionValidator prescriptionValidator;
    private final NotifyService notifyService;
    private final AuditReporter auditReporter;
    private final CouponService couponService;
    private final CompensationService effects;

    @Value("${ml.order.timeout-minutes:30}")
    private long timeoutMinutes = 30;

    public void pay(String orderNo) {
        effects.commit(orderNo, () -> {
            OrderMain order = orderMainMapper.lockOwned(orderNo);
            if (!OrderStatus.PENDING_PAY.name().equals(order.getStatus())) {
                throw new BizException(409, "当前状态不可支付");
            }
            if (order.getPayDeadline() == null || !order.getPayDeadline().isAfter(LocalDateTime.now())) {
                throw new BizException(409, "支付时间已过，请刷新订单");
            }
            if (order.getPrescriptionId() != null) {
                prescriptionValidator.validatePrescription(order.getPrescriptionId(), order.getMemberId());
            } else if (orderMainMapper.requiresPrescription(order)) {
                throw new BizException(409, "定制或含镜片订单需先绑定有效验光处方");
            }
            var stock = stock(order);
            effects.reserve(stock);
            OrderMain patch = new OrderMain();
            patch.setPendingAction("PAY");
            orderMainMapper.change(order, patch);
            effects.schedule(order, CompensationQueue.Type.PAY, stock);
            auditReporter.reportRequired("ORDER_ADVANCE", orderNo + " 受理支付，待库存确认");
            return null;
        });
    }

    private StockBatchRequest stock(OrderMain order) {
        return StockBatchRequest.of(order.getOrderNo(), order.getStoreId(), queries.items(order.getOrderNo()));
    }

    // ---------------------------------------------------------------- 取镜

    @Transactional(rollbackFor = Exception.class)
    public void verifyPickup(String orderNo, String code) {
        // 取镜核销只给店员/店长
        CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);

        OrderMain order = orderMainMapper.lockOwned(orderNo);

        if (!OrderStatus.PENDING_PICKUP.name().equals(order.getStatus())) {
            throw new BizException("当前状态不可取镜: " + OrderStatus.of(order.getStatus()).getLabel());
        }
        if (order.getPickupCode() == null || !order.getPickupCode().equalsIgnoreCase(code)) {
            throw new BizException("取镜码不正确");
        }

        OrderMain update = new OrderMain();
        update.setId(order.getId());
        update.setStatus(OrderStatus.FINISHED.name());
        update.setPickupStatus("PICKED");
        update.setPickupTime(LocalDateTime.now());
        update.setFinishTime(update.getPickupTime());
        orderMainMapper.change(order, update);
        saveEvent(orderNo, OrderStatus.PENDING_PICKUP, OrderStatus.FINISHED, "取镜核销完成");

        notifyService.push(order.getMemberId(), "取镜完成",
                "订单 " + orderNo + " 已完成取镜，感谢惠顾。镜架终身免费调修。", "PICKUP", orderNo);
        auditReporter.reportRequired("PICKUP", orderNo + " 取镜核销，订单完成");
    }

    public void advance(String orderNo, String targetStatus) {
        effects.commit(orderNo, () -> {
            OrderMain order = orderMainMapper.lockOwned(orderNo);
            OrderStatus from = OrderStatus.of(order.getStatus());
            OrderStatus to = OrderStatus.of(targetStatus);
            if (!CurrentUserGuard.isConsumer()) {
                CurrentUserGuard.requireAnyRole(STORE_MGR, SALES, HQ_OPS, SYS_ADMIN);
            }
            if (to != OrderStatus.CANCELLED) {
                throw new BizException(409, "审核、支付和履约只能通过对应流程自动推进");
            }
            if (!OrderStatus.canTransit(from, to)) throw new BizException(409, "该订单已进入履约流程，不能取消");
            cancel(order, "主动取消");
            auditReporter.reportRequired("ORDER_ADVANCE", orderNo + " 取消订单");
            return null;
        });
    }

    public void cancelByTimeout(String no) {
        effects.commit(no, () -> {
            OrderMain order = orderMainMapper.lockOwned(no);
            if (OrderStatus.PENDING_PAY.name().equals(order.getStatus()) && order.getPayDeadline() != null
                    && !order.getPayDeadline().isAfter(LocalDateTime.now())) {
                cancel(order, "超过支付期限，自动取消");
            }
            return null;
        });
    }

    private void cancel(OrderMain order, String reason) {
        String no = order.getOrderNo();
        OrderMain patch = new OrderMain();
        patch.setStatus(OrderStatus.CANCELLED.name());
        patch.setCancelTime(LocalDateTime.now());
        patch.setCancelReason(reason);
        orderMainMapper.change(order, patch);
        couponService.restoreCoupon(order.getMemberCouponId(), order.getMemberId(), no);
        effects.schedule(order, CompensationQueue.Type.RELEASE, stock(order));
        saveEvent(no, OrderStatus.of(order.getStatus()), OrderStatus.CANCELLED, reason);
    }

    public void audit(String orderNo, boolean pass, String remark) {
        effects.commit(orderNo, () -> {
            auditLocked(orderNo, pass, remark);
            return null;
        });
    }

    private void auditLocked(String orderNo, boolean pass, String remark) {
        CurrentUserGuard.requireAnyRole(ORDER_AUDIT, SYS_ADMIN);

        OrderMain order = orderMainMapper.lockOwned(orderNo);
        if (!OrderStatus.PENDING_AUDIT.name().equals(order.getStatus())) {
            throw new BizException("只有待审核订单可以审核，当前状态："
                    + OrderStatus.of(order.getStatus()).getLabel());
        }
        if (order.getOperatorUserId() != null
                && order.getOperatorUserId().equals(UserContext.userId())) {
            throw new BizException(403, "不能审核本人创建的订单");
        }
        String trimmed = remark == null ? null : remark.trim();
        if (trimmed != null && trimmed.length() > 240) throw new BizException(400, "审核备注最多 240 字");
        if (!pass && (trimmed == null || trimmed.isBlank())) {
            throw new BizException("驳回订单必须填写原因");
        }

        OrderAudit record = new OrderAudit();
        record.setOrderNo(orderNo);
        record.setAction(pass ? OrderAudit.PASS : OrderAudit.REJECT);
        record.setAuditorUserId(UserContext.userId());
        record.setAuditorName(operatorName());
        record.setRemark(trimmed);
        orderAuditMapper.insert(record);

        OrderMain update = new OrderMain();
        update.setId(order.getId());
        if (pass) {
            effects.reserve(stock(order));
            update.setStatus(OrderStatus.PENDING_PAY.name());
            update.setAuditTime(LocalDateTime.now());
            update.setPayDeadline(update.getAuditTime().plusMinutes(timeoutMinutes));
            orderMainMapper.change(order, update);
            saveEvent(orderNo, OrderStatus.PENDING_AUDIT, OrderStatus.PENDING_PAY,
                    "订单审核通过" + (trimmed == null || trimmed.isBlank() ? "" : "：" + trimmed));
            notifyService.push(order.getMemberId(), "订单审核通过，可以支付了",
                    "订单 " + orderNo + " 已通过门店审核，请在订单详情完成支付。", "ORDER", orderNo);
            auditReporter.reportRequired(ORDER_AUDIT, orderNo + " 审核通过，待支付");
        } else {
            cancel(order, "审核驳回：" + trimmed);
            notifyService.push(order.getMemberId(), "订单未通过审核",
                    "订单 " + orderNo + " 未通过门店审核：" + trimmed, "ORDER", orderNo);
            auditReporter.reportRequired(ORDER_AUDIT, orderNo + " 审核驳回：" + trimmed);
        }
    }

    /** 待审核/待支付订单可补绑有效处方；跨店处方由门店服务校验顾客授权。 */
    @Transactional(rollbackFor = Exception.class)
    public OrderMain bindPrescription(String orderNo, Long prescriptionId) {
        OrderMain order = orderMainMapper.lockOwned(orderNo);
        if (!List.of("DRAFT", "PENDING_AUDIT", "PENDING_PAY").contains(order.getStatus())) {
            throw new BizException("订单已进入履约流程，不能再更换处方");
        }
        String recordNo = prescriptionValidator.validatePrescription(prescriptionId, order.getMemberId());
        OrderMain patch = new OrderMain();
        patch.setPrescriptionId(prescriptionId);
        orderMainMapper.change(order, patch);
        order.setPrescriptionId(prescriptionId);
        order.setVersion(order.getVersion() + 1);
        OrderEvent event = new OrderEvent();
        event.setOrderNo(orderNo);
        event.setFromStatus(order.getStatus());
        event.setToStatus(order.getStatus());
        event.setOperator(operatorName());
        event.setRemark("绑定验光处方 " + recordNo);
        orderEventMapper.insert(event);
        return order;
    }

    private void saveEvent(String orderNo, OrderStatus from, OrderStatus to, String remark) {
        OrderEvent event = new OrderEvent();
        event.setOrderNo(orderNo);
        event.setFromStatus(from == null ? null : from.name());
        event.setToStatus(to.name());
        event.setOperator(operatorName());
        event.setRemark(remark);
        orderEventMapper.insert(event);
    }

    private String operatorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }
}
