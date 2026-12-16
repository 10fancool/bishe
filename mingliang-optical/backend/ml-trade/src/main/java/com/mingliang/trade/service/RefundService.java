package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.STORE_MGR;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.trade.dto.RefundRequestDTO;
import com.mingliang.trade.dto.StockBatchRequest;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.entity.OrderRefund;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import com.mingliang.trade.mapper.OrderRefundMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单退款 / 退货售后。
 *
 * 规则：
 * 1. 已支付未取镜可申请退款（REFUND）；已完成只能申请退货（RETURN）。
 * 2. 同一订单同时只能有一条待审核申请（DB 生成列唯一键兜底）。
 * 3. 申请人不能审核自己的申请，驳回必须写原因。
 * 4. 通过后：整单状态 REFUNDED、库存按明细回补、券回退、积分对平、通知与审计。
 * 5. 驳回后：订单恢复到申请前状态，不动物流、库存与积分。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundService {

    private final OrderRefundMapper refundMapper;
    private final OrderMainMapper orderMainMapper;
    private final OrderEventMapper orderEventMapper;
    private final CompensationService effects;
    private final NotifyService notifyService;
    private final AuditReporter auditReporter;
    private final OrderQueryService queries;

    @Transactional(rollbackFor = Exception.class)
    public OrderRefund request(String orderNo, RefundRequestDTO dto) {
        OrderMain order = orderMainMapper.lockOwned(orderNo);
        String type = dto.type().trim().toUpperCase();
        OrderStatus from = OrderStatus.of(order.getStatus());
        // 先判重：重复提交时提示「已有待审核」比提示状态更直接
        if (pendingOf(orderNo) != null) {
            throw new BizException(409, "该订单已有待审核的退款/退货申请，请勿重复提交");
        }
        if (!OrderStatus.canRequestRefund(from, type)) {
            throw new BizException(400, "订单当前状态为「" + from.getLabel() + "」，不支持"
                    + ("RETURN".equals(type) ? "退货/售后" : "退款")
                    + "；已支付未取镜可退款，已完成可退货");
        }
        String reason = dto.reason().trim();
        String excerpt = preview(reason);
        OrderRefund refund = new OrderRefund();
        refund.setOrderNo(orderNo);
        refund.setMemberId(order.getMemberId());
        refund.setStoreId(order.getStoreId());
        refund.setType(type);
        refund.setPreviousStatus(from.name());
        refund.setReason(reason);
        refund.setAmount(order.getTotalAmount() == null ? BigDecimal.ZERO : order.getTotalAmount());
        refund.setStatus("PENDING");
        refund.setRequestedByUserId(UserContext.userId());
        refund.setRequestedByName(operatorName());
        refund.setCreateTime(LocalDateTime.now());
        try {
            refundMapper.insert(refund);
        } catch (DuplicateKeyException e) {
            // 并发重复提交：数据库生成列唯一键兜底
            throw new BizException(409, "该订单已有待审核的退款/退货申请，请勿重复提交");
        }

        OrderMain update = new OrderMain();
        update.setId(order.getId());
        update.setStatus(OrderStatus.REFUND_REQUESTED.name());
        orderMainMapper.change(order, update);
        saveEvent(orderNo, from, OrderStatus.REFUND_REQUESTED,
                ("RETURN".equals(type) ? "申请退货/售后：" : "申请退款：") + excerpt);

        String label = "RETURN".equals(type) ? "退货" : "退款";
        notifyService.push(order.getMemberId(), label + "申请已提交",
                "订单 " + orderNo + " 的" + label + "申请已提交，门店审核后会通知结果。",
                "REFUND", orderNo);
        notifyService.pushStaff(order.getStoreId(), List.of(STORE_MGR),
                "新的" + label + "申请待审核", "订单 " + orderNo + " 申请" + label + "：" + excerpt,
                "REFUND", orderNo);
        auditReporter.report("REFUND_REQUEST",
                "订单 " + orderNo + " 申请" + label + "，原因：" + excerpt);
        return refund;
    }

    public OrderRefund review(String orderNo, boolean pass, String remark) {
        return effects.commit(orderNo, () -> reviewLocked(orderNo, pass, remark));
    }

    private OrderRefund reviewLocked(String orderNo, boolean pass, String remark) {
        OrderMain order = orderMainMapper.lockOwned(orderNo);
        OrderRefund refund = pendingOf(orderNo);
        if (refund == null) {
            throw new BizException(404, "该订单没有待审核的退款/退货申请");
        }
        if (OrderStatus.of(order.getStatus()) != OrderStatus.REFUND_REQUESTED) {
            throw new BizException(409, "订单当前不在退款审核中");
        }
        Long reviewerId = UserContext.userId();
        if (reviewerId == null) {
            throw new BizException(401, "未登录");
        }
        if (reviewerId.equals(refund.getRequestedByUserId())) {
            throw new BizException(403, "申请人不能审核自己的退款/退货申请");
        }
        String trimmed = remark == null ? null : remark.trim();
        if (trimmed != null && trimmed.length() > 500) throw new BizException(400, "审核备注最多 500 字");
        if (!pass && (trimmed == null || trimmed.isBlank())) {
            throw new BizException(400, "驳回退款/退货申请必须填写原因");
        }

        String label = "RETURN".equals(refund.getType()) ? "退货" : "退款";
        OrderRefund update = new OrderRefund();
        update.setId(refund.getId());
        update.setStatus(pass ? "APPROVED" : "REJECTED");
        update.setReviewedByUserId(reviewerId);
        update.setReviewedByName(operatorName());
        update.setReviewRemark(trimmed);
        update.setReviewTime(LocalDateTime.now());
        refundMapper.updateById(update);

        if (pass) {
            OrderMain change = new OrderMain();
            change.setPendingAction("REFUND");
            orderMainMapper.change(order, change);
            effects.schedule(order, CompensationQueue.Type.REFUND,
                    StockBatchRequest.of(orderNo, order.getStoreId(), queries.items(orderNo)));
            auditReporter.reportRequired("REFUND_APPROVE", "订单 " + orderNo + " " + label + "审核通过，待回补库存");
        } else {
            OrderStatus previous = OrderStatus.of(refund.getPreviousStatus());
            OrderMain change = new OrderMain();
            change.setId(order.getId());
            change.setStatus(previous.name());
            orderMainMapper.change(order, change);
            saveEvent(orderNo, OrderStatus.REFUND_REQUESTED, previous,
                    label + "申请驳回：" + preview(trimmed));

            notifyService.push(order.getMemberId(), label + "申请被驳回",
                    "订单 " + orderNo + " 的" + label + "申请未通过：" + preview(trimmed)
                            + "。订单已恢复原状态，如有疑问请联系门店。",
                    "REFUND", orderNo);
            auditReporter.reportRequired("REFUND_REJECT",
                    "订单 " + orderNo + " " + label + "审核驳回：" + preview(trimmed));
        }
        return refundMapper.selectById(refund.getId());
    }

    /** 待审核列表：店长看本店，总部/管理员可看全部。 */
    public PageResult<OrderRefund> page(String status, Integer page, Integer size) {
        Long scopedStore = CurrentUserGuard.resolveStore(null);
        Page<OrderRefund> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<OrderRefund> result = refundMapper.selectPage(p,
                Wrappers.<OrderRefund>lambdaQuery()
                        .eq(status != null && !status.isBlank(), OrderRefund::getStatus, status)
                        .eq(scopedStore != null, OrderRefund::getStoreId, scopedStore)
                        .orderByDesc(OrderRefund::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    /** 某订单的全部退款/退货申请（含历史驳回记录），供详情页展示。 */
    public List<OrderRefund> byOrder(String orderNo) {
        queries.requireOrder(orderNo);
        return refundMapper.selectList(Wrappers.<OrderRefund>lambdaQuery()
                .eq(OrderRefund::getOrderNo, orderNo)
                .orderByDesc(OrderRefund::getId));
    }

    public OrderRefund pendingOf(String orderNo) {
        return refundMapper.selectOne(Wrappers.<OrderRefund>lambdaQuery()
                .eq(OrderRefund::getOrderNo, orderNo)
                .eq(OrderRefund::getStatus, "PENDING")
                .last("limit 1"));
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
        String name = UserContext.username();
        return name == null ? "system" : name;
    }

    // Full text lives on order_refund. Derived events and notifications have shorter columns.
    private String preview(String text) {
        if (text.codePointCount(0, text.length()) <= 200) return text;
        return text.substring(0, text.offsetByCodePoints(0, 200)) + "…";
    }
}
