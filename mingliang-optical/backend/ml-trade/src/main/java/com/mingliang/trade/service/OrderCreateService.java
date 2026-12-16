package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.trade.client.MemberClient;
import com.mingliang.trade.client.MemberScopeGuard;
import com.mingliang.trade.dto.CreateOrderDTO;
import com.mingliang.trade.dto.StockBatchRequest;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderItem;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.entity.OrderRequest;
import com.mingliang.trade.entity.ProductSku;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderItemMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import com.mingliang.trade.mapper.OrderRequestMapper;
import com.mingliang.trade.mapper.ProductSkuMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderCreateService {
    private final OrderMainMapper orderMainMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderEventMapper orderEventMapper;
    private final OrderRequestMapper orderRequestMapper;
    private final ProductSkuMapper skuMapper;
    private final MemberClient memberClient;
    private final NotifyService notifyService;
    private final AuditReporter auditReporter;
    private final CouponService couponService;
    private final MemberScopeGuard memberScopeGuard;
    private final OrderQueryService queries;
    private final PrescriptionValidator prescriptionValidator;
    private final CompensationService effects;

    public OrderMain create(CreateOrderDTO dto) {
        // 消费者只能给自己下单；门店角色只能给本店下单
        CurrentUserGuard.checkMember(dto.memberId());
        CurrentUserGuard.checkStore(dto.storeId());
        boolean delegated = !CurrentUserGuard.isConsumer();
        if (delegated) {
            // 代客下单是接待动作：仅店员/店长/总部/管理员。此前 LAB/QC/OPTOMETRY 也能
            // 为本店会员下单锁库存，与预约/调修的代客口径不一致。
            CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);
            if (dto.delegationReason() == null || dto.delegationReason().isBlank()) {
                throw new BizException("员工代客下单必须填写委托依据");
            }
            // 会员归属校验：只有本店会员或尚未开卡的会员可以代客下单
            memberScopeGuard.checkServiceable(dto.memberId(), dto.storeId());
        }

        // 处方校验：必须存在、属于本会员、且未被驳回
        if (dto.prescriptionId() != null) {
            prescriptionValidator.validatePrescription(dto.prescriptionId(), dto.memberId());
        }

        // Reject an unrepresentable aggregate before creating the durable rollback task.
        var totals = new HashMap<Long, Integer>();
        try {
            dto.items().forEach(i -> totals.merge(i.skuId(), i.qty(), Math::addExact));
        } catch (ArithmeticException overflow) {
            throw new BizException(400, "商品数量合计超出范围");
        }
        String orderNo = "MO" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        var stock = new StockBatchRequest(orderNo, totals.entrySet().stream()
                .map(e -> new StockBatchRequest.Item(e.getKey(), dto.storeId(), e.getValue())).toList());
        return effects.create(stock, dto.memberId(), dto.pointsToUse(),
                () -> persist(dto, delegated, orderNo, stock));
    }

    private OrderMain persist(CreateOrderDTO dto, boolean delegated, String orderNo, StockBatchRequest stock) {
        // 幂等：先占位再干活，重复请求在这里就被挡住，不会重复锁库存
        if (dto.requestId() != null && !dto.requestId().isBlank()) {
            OrderRequest record = new OrderRequest();
            record.setRequestId(dto.requestId());
            record.setOrderNo(orderNo);
            try {
                orderRequestMapper.insert(record);
            } catch (DuplicateKeyException e) {
                OrderRequest exist = orderRequestMapper.selectOne(
                        Wrappers.<OrderRequest>lambdaQuery().eq(OrderRequest::getRequestId, dto.requestId()));
                if (exist != null) {
                    OrderMain existingOrder = queries.requireOrder(exist.getOrderNo());
                    if (!dto.memberId().equals(existingOrder.getMemberId()) || !dto.storeId().equals(existingOrder.getStoreId())) {
                        throw new BizException(409, "请求号已被其他会员或门店使用");
                    }
                    if (delegated && existingOrder.getOperatorUserId() != null
                            && !existingOrder.getOperatorUserId().equals(UserContext.userId())) {
                        throw new BizException(409, "请求号已被其他经办人使用");
                    }
                    log.info("重复下单请求，直接返回已创建订单 requestId={}, orderNo={}",
                            dto.requestId(), exist.getOrderNo());
                    return existingOrder;
                }
                throw new BizException("重复提交，请勿多次点击");
            }
        }

        List<OrderItem> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int pointsUsed = 0;
        var ids = dto.items().stream().map(CreateOrderDTO.Item::skuId).distinct().toList();
        var quotes = skuMapper.quotes(ids).stream().collect(java.util.stream.Collectors.toMap(ProductSku::getId, s -> s));
        for (CreateOrderDTO.Item it : dto.items()) {
            ProductSku sku = quotes.get(it.skuId());
            if (sku == null || (sku.getStatus() != null && sku.getStatus() == 0)) {
                throw new BizException("商品不存在或已下架: " + it.skuId());
            }
            total = total.add(sku.getPrice().multiply(BigDecimal.valueOf(it.qty())));

            OrderItem item = new OrderItem();
            item.setOrderNo(orderNo);
            item.setSkuId(sku.getId());
            // 明细快照写「商品名 + 规格」，不要写 sku_code，否则顾客看到的是 FRAME-BLON-BJ1234
            String displayName = sku.getDisplayName();
            item.setSkuName(displayName == null || displayName.isBlank()
                    ? sku.getSkuCode() : displayName.trim());
            item.setSpec(sku.getSpec());
            item.setPrice(sku.getPrice());
            item.setQty(it.qty());
            items.add(item);

        }

        effects.reserve(stock);
        BigDecimal pointsDiscount = BigDecimal.ZERO;
        BigDecimal couponDiscount = couponService.previewDiscount(
                dto.memberId(), dto.memberCouponId(), total);
        BigDecimal afterCoupon = total.subtract(couponDiscount);
        int requestedPoints = dto.pointsToUse() == null ? 0 : dto.pointsToUse();
        if (requestedPoints < 0) {
            throw new BizException("使用积分不能为负数");
        }
        if (requestedPoints > 0) {
            if (requestedPoints % 100 != 0) {
                throw new BizException("使用积分必须为 100 的整数倍");
            }
            int maxPoints = afterCoupon.multiply(BigDecimal.valueOf(20))
                    .min(BigDecimal.valueOf(Integer.MAX_VALUE)).setScale(0, RoundingMode.DOWN).intValueExact();
            maxPoints = (maxPoints / 100) * 100;
            if (requestedPoints > maxPoints) {
                throw new BizException("本单最多可使用 " + maxPoints + " 积分");
            }
            R<Map<String, Object>> result = memberClient.redeem(
                    dto.memberId(), requestedPoints, orderNo,
                    "订单 " + orderNo + " 积分抵扣");
            if (result == null || result.getCode() != 0) {
                throw new BizException("积分抵扣失败："
                        + (result == null ? "会员服务无响应" : result.getMsg()));
            }
            pointsUsed = requestedPoints;
            pointsDiscount = BigDecimal.valueOf(requestedPoints)
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.DOWN);
        }

        OrderMain order = new OrderMain();
        order.setOrderNo(orderNo);
        order.setMemberId(dto.memberId());
        order.setOperatorUserId(UserContext.userId());
        order.setOperatorName(operatorName());
        order.setDelegationReason(delegated ? dto.delegationReason().trim() : "顾客本人办理");
        order.setPrescriptionId(dto.prescriptionId());
        order.setStoreId(dto.storeId());
        order.setTotalAmount(afterCoupon.subtract(pointsDiscount).max(BigDecimal.ZERO));
        order.setMemberCouponId(dto.memberCouponId());
        order.setCouponDiscount(couponDiscount);
        order.setPointsUsed(pointsUsed);
        order.setPointsDiscount(pointsDiscount);
        order.setPointsEarned(0);
        order.setLensType(dto.lensType() == null || dto.lensType().isBlank() ? "STOCK" : dto.lensType());
        order.setPickupType(dto.pickupType() == null || dto.pickupType().isBlank() ? "STORE" : dto.pickupType());
        order.setStatus(OrderStatus.PENDING_AUDIT.name());
        order.setRemark(dto.remark());
        order.setExpectTime(LocalDateTime.now().plusDays("CUSTOM".equals(order.getLensType()) ? 7 : 3));
        order.setVersion(0);
        orderMainMapper.insert(order);

        items.forEach(orderItemMapper::insert);
        notifyService.pushStaff(order.getStoreId(), List.of(ORDER_AUDIT),
                "新订单待审核",
                "订单 " + orderNo + " 已提交，等待订单审核岗处理。",
                "ORDER_AUDIT", orderNo);
        if (dto.memberCouponId() != null) {
            couponService.useCoupon(dto.memberId(), dto.memberCouponId(), orderNo, total);
        }
        OrderEvent event = new OrderEvent();
        event.setOrderNo(orderNo);
        event.setToStatus(OrderStatus.PENDING_AUDIT.name());
        event.setOperator(operatorName());
        event.setRemark("创建订单");
        orderEventMapper.insert(event);
        auditReporter.report("ORDER_CREATE",
                "订单 " + orderNo + " 经办人 " + operatorName()
                        + "，权益会员 " + dto.memberId()
                        + "，依据 " + order.getDelegationReason());
        return order;

    }

    private String operatorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }
}
