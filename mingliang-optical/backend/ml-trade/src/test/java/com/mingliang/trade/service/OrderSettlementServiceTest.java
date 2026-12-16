package com.mingliang.trade.service;

import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.trade.client.InventoryClient;
import com.mingliang.trade.dto.StockBatchRequest;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderItemMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import com.mingliang.trade.service.CompensationQueue.Job;
import com.mingliang.trade.service.CompensationQueue.Payload;
import com.mingliang.trade.service.CompensationQueue.Type;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class OrderSettlementServiceTest {
    private final OrderMainMapper orders = mock(OrderMainMapper.class);
    private final OrderEventMapper events = mock(OrderEventMapper.class);
    private final InventoryClient inventory = mock(InventoryClient.class);
    private final CompensationQueue queue = mock(CompensationQueue.class);
    private final LabService labs = mock(LabService.class);
    private final CouponService coupons = mock(CouponService.class);
    private final NotifyService notify = mock(NotifyService.class);
    private final OrderSettlementService settlement = new OrderSettlementService(
            orders, mock(OrderItemMapper.class), events, inventory, queue, labs, coupons, notify);
    private final StockBatchRequest batch = new StockBatchRequest("order", List.of(new StockBatchRequest.Item(5L, 1L, 1)));
    private final OrderMain order = new OrderMain();

    private Job job(Type type, String state) {
        order.setStatus(state);
        order.setPendingAction(type.name());
        order.setOrderNo("order");
        order.setMemberId(2L);
        order.setPointsEarned(100);
        order.setMemberCouponId(3L);
        order.setTotalAmount(new BigDecimal("100.00"));
        when(orders.lock("order")).thenReturn(order);
        return new Job(1, "order", type, new Payload(2L, 0, batch, "staff"));
    }

    @Test
    void failedPaymentDoesNotStartLabOrPublishSuccess() {
        Job pay = job(Type.PAY, "PENDING_PAY");
        when(inventory.confirmBatch(batch)).thenReturn(R.fail(503, "retry"));
        assertThrows(BizException.class, () -> settlement.finish(pay));
        verify(orders, never()).change(any(), any());
        verifyNoInteractions(events, labs, notify, queue);
    }

    @Test
    void failedReturnDoesNotRestorePointsOrCoupon() {
        Job refund = job(Type.REFUND, "REFUND_REQUESTED");
        when(inventory.returnBatch(batch)).thenReturn(null);
        assertThrows(BizException.class, () -> settlement.finish(refund));
        verifyNoInteractions(events, coupons, labs, notify, queue);
    }

    @Test
    void retryCannotSettleCancelledOrder() {
        Job obsolete = job(Type.PAY, "CANCELLED");
        assertThrows(BizException.class, () -> settlement.finish(obsolete));
        verifyNoInteractions(inventory, events, coupons, labs, notify, queue);
    }

    @Test
    void refundClosesLabAndReversesBothPointsFlows() {
        Job refund = job(Type.REFUND, "REFUND_REQUESTED");
        when(inventory.returnBatch(batch)).thenReturn(R.ok());
        settlement.finish(refund);
        verify(labs).cancelForRefund("order");
        verify(coupons).restoreCoupon(3L, 2L, "order");
        verify(queue).reverseUsed(order);
        verify(queue).put("order", Type.REVERSE_EARN, 2L, 100, null);
        verify(orders).change(eq(order), argThat(p -> "REFUNDED".equals(p.getStatus())));
    }
}
