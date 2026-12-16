package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.trade.entity.OrderAudit;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderItem;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.OrderAuditMapper;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单审核：职责分离 + 驳回补偿 + 通用推进不得绕过审核。
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceAuditTest {

    @Mock private OrderMainMapper orderMainMapper;
    @Mock private OrderEventMapper orderEventMapper;
    @Mock private OrderAuditMapper orderAuditMapper;
    @Mock private OrderQueryService queries;
    @Mock private CompensationService effects;
    @Mock private NotifyService notifyService;
    @Mock private AuditReporter auditReporter;
    @Mock private CouponService couponService;
    @Mock private PrescriptionValidator prescriptionValidator;

    @org.junit.jupiter.api.BeforeEach
    void executeBusinessLogic() {
        when(effects.commit(any(), any())).thenAnswer(call ->
                ((java.util.function.Supplier<?>) call.getArgument(1)).get());
    }

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void auditRequiresOrderAuditRole() {
        login(2L, "manager01", 1L, List.of(STORE_MGR));

        BizException e = assertThrows(BizException.class,
                () -> service().audit("MO1", true, null));

        assertEquals(403, e.getCode());
        verify(orderAuditMapper, never()).insert(any(OrderAudit.class));
    }

    @Test
    void auditorCannotAuditOwnOrder() {
        login(2L, "manager01", 1L, List.of(ORDER_AUDIT));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_AUDIT, 2L));

        BizException e = assertThrows(BizException.class,
                () -> service().audit("MO1", true, null));

        assertTrue(e.getMessage().contains("本人"));
        verify(orderAuditMapper, never()).insert(any(OrderAudit.class));
    }

    @Test
    void passMovesOrderToPendingPayAndWritesAuditRecord() {
        login(2L, "manager01", 1L, List.of(ORDER_AUDIT));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_AUDIT, 4L));
        when(orderAuditMapper.insert(any(OrderAudit.class))).thenReturn(1);
        when(orderEventMapper.insert(any(OrderEvent.class))).thenReturn(1);

        when(queries.items("MO1")).thenReturn(List.of(item()));
        service().audit("MO1", true, "处方与光度核对无误");

        ArgumentCaptor<OrderMain> update = ArgumentCaptor.forClass(OrderMain.class);
        verify(orderMainMapper).change(any(), update.capture());
        assertEquals(OrderStatus.PENDING_PAY.name(), update.getValue().getStatus());

        assertEquals(update.getValue().getAuditTime().plusMinutes(30), update.getValue().getPayDeadline());
        verify(effects).reserve(any());
        ArgumentCaptor<OrderAudit> audit = ArgumentCaptor.forClass(OrderAudit.class);
        verify(orderAuditMapper).insert(audit.capture());
        assertEquals(OrderAudit.PASS, audit.getValue().getAction());
        assertEquals("manager01", audit.getValue().getAuditorName());
        assertEquals("处方与光度核对无误", audit.getValue().getRemark());
    }

    @Test
    void secondAuditorCannotAuditOrderAlreadyMovedToPendingPay() {
        login(2L, "manager01", 1L, List.of(ORDER_AUDIT));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_PAY, 4L));

        BizException e = assertThrows(BizException.class,
                () -> service().audit("MO1", true, "重复审核"));

        assertTrue(e.getMessage().contains("只有待审核订单可以审核"));
        verify(orderAuditMapper, never()).insert(any(OrderAudit.class));
        verify(orderMainMapper, never()).change(any(), any());
    }

    @Test
    void rejectReleasesStockAndCancelsOrder() {
        login(2L, "manager01", 1L, List.of(ORDER_AUDIT));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_AUDIT, 4L));
        when(queries.items("MO1")).thenReturn(List.of(item()));
        when(orderAuditMapper.insert(any(OrderAudit.class))).thenReturn(1);
        when(orderEventMapper.insert(any(OrderEvent.class))).thenReturn(1);

        service().audit("MO1", false, "处方已过期，请重新验光");

        verify(effects).schedule(any(), org.mockito.ArgumentMatchers.eq(CompensationQueue.Type.RELEASE), any());
        ArgumentCaptor<OrderMain> update = ArgumentCaptor.forClass(OrderMain.class);
        verify(orderMainMapper).change(any(), update.capture());
        assertEquals(OrderStatus.CANCELLED.name(), update.getValue().getStatus());

        ArgumentCaptor<OrderAudit> audit = ArgumentCaptor.forClass(OrderAudit.class);
        verify(orderAuditMapper).insert(audit.capture());
        assertEquals(OrderAudit.REJECT, audit.getValue().getAction());
    }

    @Test
    void rejectWithoutRemarkIsRejected() {
        login(2L, "manager01", 1L, List.of(ORDER_AUDIT));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_AUDIT, 4L));

        BizException e = assertThrows(BizException.class,
                () -> service().audit("MO1", false, "  "));

        assertTrue(e.getMessage().contains("原因"));
        verify(orderAuditMapper, never()).insert(any(OrderAudit.class));
    }

    @Test
    void genericAdvanceCannotSkipAudit() {
        login(2L, "sales01", 1L, List.of(SALES));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_AUDIT, 2L));

        BizException e = assertThrows(BizException.class,
                () -> service().advance("MO1", OrderStatus.PENDING_PAY.name()));

        assertTrue(e.getMessage().contains("审核"));
        verify(orderMainMapper, never()).change(any(), any());
    }

    @Test
    void genericAdvanceCannotSkipPayment() {
        login(2L, "sales01", 1L, List.of(SALES));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_PAY, 2L));

        BizException e = assertThrows(BizException.class,
                () -> service().advance("MO1", OrderStatus.PENDING_LAB.name()));

        assertTrue(e.getMessage().contains("支付"));
        verify(orderMainMapper, never()).change(any(), any());
    }

    @Test
    void genericAdvanceCannotBypassLabWorkflow() {
        login(2L, "sales01", 1L, List.of(SALES));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_LAB, 2L));

        BizException e = assertThrows(BizException.class,
                () -> service().advance("MO1", OrderStatus.LAB.name()));

        assertTrue(e.getMessage().contains("自动推进"));
        verify(orderMainMapper, never()).change(any(), any());
    }

    @Test
    void pendingPayOrderCanStillBeCancelledViaAdvance() {
        login(2L, "sales01", 1L, List.of(SALES));
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order("MO1", OrderStatus.PENDING_PAY, 2L));
        when(queries.items("MO1")).thenReturn(List.of(item()));
        when(orderEventMapper.insert(any(OrderEvent.class))).thenReturn(1);

        service().advance("MO1", OrderStatus.CANCELLED.name());

        ArgumentCaptor<OrderMain> update = ArgumentCaptor.forClass(OrderMain.class);
        verify(orderMainMapper).change(any(), update.capture());
        assertEquals(OrderStatus.CANCELLED.name(), update.getValue().getStatus());
    }

    // ---------------------------------------------------------------- 辅助

    private OrderService service() {
        return new OrderService(orderMainMapper, orderEventMapper, orderAuditMapper, queries,
                prescriptionValidator, notifyService, auditReporter, couponService, effects);
    }

    private void login(Long userId, String username, Long storeId, List<String> roles) {
        LoginUser user = new LoginUser();
        user.setUserId(userId);
        user.setUsername(username);
        user.setStoreId(storeId);
        user.setRoles(roles);
        user.setResourceGrants(List.of());
        UserContext.set(user);
    }

    private OrderMain order(String orderNo, OrderStatus status, Long operatorUserId) {
        OrderMain order = new OrderMain();
        order.setId(100L);
        order.setOrderNo(orderNo);
        order.setStatus(status.name());
        order.setStoreId(1L);
        order.setMemberId(9L);
        order.setOperatorUserId(operatorUserId);
        order.setTotalAmount(java.math.BigDecimal.valueOf(420));
        return order;
    }

    private OrderItem item() {
        OrderItem item = new OrderItem();
        item.setSkuId(1L);
        item.setQty(1);
        return item;
    }
}
