package com.mingliang.trade.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.trade.dto.RefundRequestDTO;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderItem;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.entity.OrderRefund;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import com.mingliang.trade.mapper.OrderRefundMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;

import static com.mingliang.common.security.RoleCode.STORE_MGR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RefundServiceTest {

    @Mock
    private OrderRefundMapper refundMapper;
    @Mock
    private OrderMainMapper orderMainMapper;
    @Mock
    private OrderEventMapper orderEventMapper;
    @Mock private CompensationService effects;
    @Mock private OrderQueryService queries;
    @Mock
    private NotifyService notifyService;
    @Mock
    private AuditReporter auditReporter;
    @org.junit.jupiter.api.BeforeEach
    void executeBusinessLogic() {
        when(effects.commit(any(), any())).thenAnswer(call ->
                ((java.util.function.Supplier<?>) call.getArgument(1)).get());
    }

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    private RefundService service() {
        return new RefundService(refundMapper, orderMainMapper, orderEventMapper, effects,
                notifyService, auditReporter, queries);
    }

    private void loginStaff(Long userId, String username) {
        UserContext.set(new LoginUser(userId, username, 1L, null,
                List.of(STORE_MGR), List.of(), false));
    }

    private OrderMain order(String status) {
        OrderMain order = new OrderMain();
        order.setId(100L);
        order.setOrderNo("MO1");
        order.setMemberId(9L);
        order.setStoreId(1L);
        order.setStatus(status);
        order.setTotalAmount(BigDecimal.valueOf(420));
        order.setPointsUsed(100);
        order.setPointsEarned(420);
        order.setMemberCouponId(7L);
        return order;
    }

    private OrderRefund pendingRefund(Long requesterId) {
        OrderRefund refund = new OrderRefund();
        refund.setId(5L);
        refund.setOrderNo("MO1");
        refund.setMemberId(9L);
        refund.setStoreId(1L);
        refund.setType("REFUND");
        refund.setPreviousStatus(OrderStatus.PENDING_LAB.name());
        refund.setReason("不想买了");
        refund.setStatus("PENDING");
        refund.setRequestedByUserId(requesterId);
        return refund;
    }

    private void stubOrder(OrderMain order) {
        when(orderMainMapper.lockOwned("MO1")).thenReturn(order);
    }

    @Test
    void unPaidOrderCannotRequestRefund() {
        stubOrder(order(OrderStatus.PENDING_PAY.name()));

        BizException error = assertThrows(BizException.class,
                () -> service().request("MO1", new RefundRequestDTO("REFUND", "不想要了")));

        assertEquals(400, error.getCode());
        assertEquals(true, error.getMessage().contains("不支持"));
        verify(refundMapper, never()).insert(any(OrderRefund.class));
    }

    @Test
    void finishedOrderCanOnlyReturn() {
        stubOrder(order(OrderStatus.FINISHED.name()));

        BizException error = assertThrows(BizException.class,
                () -> service().request("MO1", new RefundRequestDTO("REFUND", "想退")));
        assertEquals(true, error.getMessage().contains("不支持"));

        // 同一张已完成订单改成退货则可以进入申请
        when(refundMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        service().request("MO1", new RefundRequestDTO("RETURN", "镜片不适"));
        verify(refundMapper).insert(any(OrderRefund.class));
    }

    @Test
    void duplicatePendingRequestIsRejected() {
        stubOrder(order(OrderStatus.PENDING_LAB.name()));
        when(refundMapper.selectOne(any(Wrapper.class))).thenReturn(pendingRefund(9L));

        BizException error = assertThrows(BizException.class,
                () -> service().request("MO1", new RefundRequestDTO("REFUND", "退")));
        assertEquals(409, error.getCode());
        verify(refundMapper, never()).insert(any(OrderRefund.class));
    }

    @Test
    void requestMovesOrderIntoRefundReview() {
        stubOrder(order(OrderStatus.PENDING_LAB.name()));
        when(refundMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        loginStaff(9L, "13900001234");

        service().request("MO1", new RefundRequestDTO("REFUND", "改主意了"));

        ArgumentCaptor<OrderRefund> refund = ArgumentCaptor.forClass(OrderRefund.class);
        verify(refundMapper).insert(refund.capture());
        assertEquals("PENDING", refund.getValue().getStatus());
        assertEquals(OrderStatus.PENDING_LAB.name(), refund.getValue().getPreviousStatus());
        assertEquals(BigDecimal.valueOf(420), refund.getValue().getAmount());

        ArgumentCaptor<OrderMain> update = ArgumentCaptor.forClass(OrderMain.class);
        verify(orderMainMapper).change(any(), update.capture());
        assertEquals(OrderStatus.REFUND_REQUESTED.name(), update.getValue().getStatus());

        ArgumentCaptor<OrderEvent> event = ArgumentCaptor.forClass(OrderEvent.class);
        verify(orderEventMapper).insert(event.capture());
        assertEquals(OrderStatus.REFUND_REQUESTED.name(), event.getValue().getToStatus());
        verify(notifyService).push(eq(9L), anyString(), anyString(), eq("REFUND"), eq("MO1"));
    }

    // ---------------------------------------------------------------- 审核

    @Test
    void requesterCannotReviewOwnRequest() {
        stubOrder(order(OrderStatus.REFUND_REQUESTED.name()));
        when(refundMapper.selectOne(any(Wrapper.class))).thenReturn(pendingRefund(2L));
        loginStaff(2L, "manager01");

        BizException error = assertThrows(BizException.class,
                () -> service().review("MO1", true, "同意"));

        assertEquals(403, error.getCode());
        assertEquals("申请人不能审核自己的退款/退货申请", error.getMessage());
        verify(refundMapper, never()).updateById(any(OrderRefund.class));
    }

    @Test
    void rejectRequiresReason() {
        stubOrder(order(OrderStatus.REFUND_REQUESTED.name()));
        when(refundMapper.selectOne(any(Wrapper.class))).thenReturn(pendingRefund(9L));
        loginStaff(2L, "manager01");

        BizException error = assertThrows(BizException.class,
                () -> service().review("MO1", false, " "));
        assertEquals(400, error.getCode());
        assertEquals("驳回退款/退货申请必须填写原因", error.getMessage());
        verify(orderMainMapper, never()).change(any(), any());
    }

    @Test
    void rejectRestoresPreviousStatus() {
        stubOrder(order(OrderStatus.REFUND_REQUESTED.name()));
        when(refundMapper.selectOne(any(Wrapper.class))).thenReturn(pendingRefund(9L));
        loginStaff(2L, "manager01");

        service().review("MO1", false, "商品无质量问题");

        ArgumentCaptor<OrderMain> update = ArgumentCaptor.forClass(OrderMain.class);
        verify(orderMainMapper).change(any(), update.capture());
        assertEquals(OrderStatus.PENDING_LAB.name(), update.getValue().getStatus());
        verify(effects, never()).schedule(any(), any(), any());
    }

    @Test
    void approveSchedulesRefundWithoutPrematureCompletion() {
        OrderMain order = order(OrderStatus.REFUND_REQUESTED.name());
        stubOrder(order);
        when(refundMapper.selectOne(any(Wrapper.class))).thenReturn(pendingRefund(9L));
        OrderItem item = new OrderItem();
        item.setSkuId(6L);
        item.setQty(2);
        when(queries.items("MO1")).thenReturn(List.of(item));
        loginStaff(2L, "manager01");
        service().review("MO1", true, "同意退款");
        ArgumentCaptor<OrderMain> patch = ArgumentCaptor.forClass(OrderMain.class);
        verify(orderMainMapper).change(eq(order), patch.capture());
        assertEquals("REFUND", patch.getValue().getPendingAction());
        org.junit.jupiter.api.Assertions.assertNull(patch.getValue().getStatus());
        verify(effects).schedule(eq(order), eq(CompensationQueue.Type.REFUND), any());
        verify(notifyService, never()).push(any(),any(),any(),any(),any());
    }

    @Test
    void missingItemsCannotBeReportedAsRestored() {
        stubOrder(order(OrderStatus.REFUND_REQUESTED.name()));
        when(refundMapper.selectOne(any(Wrapper.class))).thenReturn(pendingRefund(9L));
        loginStaff(2L, "manager01");
        assertThrows(BizException.class, () -> service().review("MO1", true, "同意"));
        verify(effects, never()).schedule(any(),any(),any());
    }

    @Test
    void processingOrderCannotBeReviewedAgain() {
        when(orderMainMapper.lockOwned("MO1")).thenThrow(new BizException(409, "订单正在处理"));
        assertEquals(409, assertThrows(BizException.class, () -> service().review("MO1", true, null)).getCode());
        verify(refundMapper, never()).updateById(any(OrderRefund.class));
    }
}
