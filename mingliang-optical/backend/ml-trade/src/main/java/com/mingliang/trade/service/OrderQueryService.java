package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.trade.client.MemberClient;
import com.mingliang.trade.client.OptometryClient;
import com.mingliang.trade.client.StoreClient;
import com.mingliang.trade.entity.OrderAudit;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderItem;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.OrderAuditMapper;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderItemMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import com.mingliang.trade.vo.OrderDetailVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderQueryService {
    private final OrderMainMapper orderMainMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderEventMapper orderEventMapper;
    private final OrderAuditMapper orderAuditMapper;
    private final MemberClient memberClient;
    private final OptometryClient optometryClient;
    private final StoreClient storeClient;

    @Value("${ml.order.audit-timeout-minutes:1440}")
    private long auditTimeoutMinutes;

    public List<OrderAudit> audits(String orderNo) {
        requireOrder(orderNo);
        return auditRecords(orderNo);
    }

    private List<OrderAudit> auditRecords(String orderNo) {
        return orderAuditMapper.selectList(Wrappers.<OrderAudit>lambdaQuery()
                .eq(OrderAudit::getOrderNo, orderNo)
                .orderByAsc(OrderAudit::getId));
    }

    public OrderDetailVO detail(String orderNo) {
        OrderMain order = requireOrder(orderNo);
        if (!canSeePickupCode()) {
            order.setPickupCode(null);
        }
        enrichDisplayNames(List.of(order));
        order.setRequiresPrescription(orderMainMapper.requiresPrescription(order));
        return new OrderDetailVO(order, items(orderNo), events(orderNo),
                OrderStatus.of(order.getStatus()).getLabel(), auditRecords(orderNo));
    }

    private boolean canSeePickupCode() {
        if (CurrentUserGuard.isConsumer()) {
            return true; // 顾客看自己的订单，取镜码是取镜凭证
        }
        List<String> roles = UserContext.roles();
        return roles.contains(SALES) || roles.contains(STORE_MGR)
                || roles.contains(HQ_OPS) || roles.contains(SYS_ADMIN);
    }

    private void enrichDisplayNames(List<OrderMain> orders) {
        var members = lookup(orders, OrderMain::getMemberId, memberClient::displayNames);
        var stores = lookup(orders, OrderMain::getStoreId, storeClient::displayNames);
        var prescriptions = lookup(orders, OrderMain::getPrescriptionId, optometryClient::displayNames);
        for (var order : orders) {
            order.setMemberName(members.get(order.getMemberId()));
            order.setStoreName(stores.get(order.getStoreId()));
            order.setPrescriptionNo(prescriptions.get(order.getPrescriptionId()));
        }
    }

    private Map<Long, String> lookup(List<OrderMain> orders, Function<OrderMain, Long> key,
                                    Function<List<Long>, R<Map<Long, String>>> batch) {
        var ids = orders.stream().map(key).filter(Objects::nonNull).distinct().toList();
        Map<Long, String> names = new HashMap<>();
        for (int start = 0; start < ids.size(); start += 200) {
            try {
                var result = batch.apply(ids.subList(start, Math.min(start + 200, ids.size())));
                if (result != null && result.getCode() == 0 && result.getData() != null) names.putAll(result.getData());
            } catch (RuntimeException e) {
                log.warn("批量获取订单展示信息失败: {}", e.getClass().getSimpleName());
            }
        }
        return names;
    }

    private void maskPickupCode(OrderMain order) {
        if (order != null && !canSeePickupCode()) {
            order.setPickupCode(null);
        }
    }

    public OrderMain requireOrder(String orderNo) {
        OrderMain order = orderMainMapper.selectOne(
                Wrappers.<OrderMain>lambdaQuery().eq(OrderMain::getOrderNo, orderNo));
        if (order == null) {
            throw new BizException("订单不存在: " + orderNo);
        }
        // 归属校验：消费者只能看自己的订单，门店角色只能看本店订单
        CurrentUserGuard.checkMember(order.getMemberId());
        CurrentUserGuard.checkStore(order.getStoreId());
        return order;
    }

    public List<OrderItem> items(String orderNo) {
        return orderItemMapper.selectList(
                Wrappers.<OrderItem>lambdaQuery().eq(OrderItem::getOrderNo, orderNo));
    }

    public List<OrderEvent> events(String orderNo) {
        return orderEventMapper.selectList(
                Wrappers.<OrderEvent>lambdaQuery()
                        .eq(OrderEvent::getOrderNo, orderNo)
                        .orderByAsc(OrderEvent::getId));
    }

    private LambdaQueryWrapper<OrderMain> filters(String status, Long storeId, Long memberId, String keyword) {
        Scope scope = resolveScope(storeId, memberId);
        String trimmed = keyword == null ? null : keyword.trim();
        boolean hasKeyword = trimmed != null && !trimmed.isBlank();
        Long keywordMemberId = null;
        if (hasKeyword) {
            try {
                keywordMemberId = Long.valueOf(trimmed);
            } catch (NumberFormatException ignored) {
                // 非数字关键字只匹配订单号
            }
        }
        Long finalKeywordMemberId = keywordMemberId;
        boolean overdue = "AUDIT_OVERDUE".equals(status);
        return Wrappers.<OrderMain>lambdaQuery()
                .eq(status != null && !status.isBlank(), OrderMain::getStatus, overdue ? OrderStatus.PENDING_AUDIT.name() : status)
                .lt(overdue, OrderMain::getCreateTime, overdue ? LocalDateTime.now().minusMinutes(auditTimeoutMinutes) : null)
                .eq(scope.storeId != null, OrderMain::getStoreId, scope.storeId)
                .eq(scope.memberId != null, OrderMain::getMemberId, scope.memberId)
                .and(hasKeyword, q -> q
                        .like(OrderMain::getOrderNo, trimmed)
                        .or(finalKeywordMemberId != null)
                        .eq(finalKeywordMemberId != null, OrderMain::getMemberId, finalKeywordMemberId))
                .orderByDesc(OrderMain::getId);
    }

    public List<OrderMain> list(String status, Long storeId, Long memberId) {
        List<OrderMain> orders = orderMainMapper.selectList(filters(status, storeId, memberId, null));
        orders.forEach(this::maskPickupCode);
        enrichDisplayNames(orders);
        return orders;
    }

    public List<OrderMain> exportRows(String status, Long storeId, Long memberId, String keyword) {
        List<OrderMain> rows = orderMainMapper.selectList(filters(status, storeId, memberId, keyword).last("limit 5000"));
        rows.forEach(this::maskPickupCode);
        return rows;
    }

    public PageResult<OrderMain> page(String status, Long storeId, Long memberId,
                                      String keyword, int page, int size) {
        Page<OrderMain> result = orderMainMapper.selectPage(new Page<>(PageQuery.page(page), PageQuery.size(size)),
                filters(status, storeId, memberId, keyword));
        result.getRecords().forEach(this::maskPickupCode);
        enrichDisplayNames(result.getRecords());
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    /** 统一处理「消费者看自己 / 门店角色看本店 / 总部看全部」 */
    private Scope resolveScope(Long storeId, Long memberId) {
        if (CurrentUserGuard.isConsumer()) {
            Long mine = UserContext.memberId();
            if (mine == null) {
                throw new BizException(403, "当前账号未绑定会员档案");
            }
            return new Scope(null, mine);
        }
        if (!CurrentUserGuard.isPrivileged()) {
            Long scoped = CurrentUserGuard.resolveStore(storeId);
            return new Scope(scoped, memberId);
        }
        return new Scope(storeId, memberId);
    }

    private record Scope(Long storeId, Long memberId) {
    }
}
