package com.mingliang.trade.enums;

import com.mingliang.common.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderStatusTest {

    @Test
    void allowsTheNormalFulfillmentPath() {
        assertTrue(OrderStatus.canTransit(OrderStatus.PENDING_AUDIT, OrderStatus.PENDING_PAY));
        assertTrue(OrderStatus.canTransit(OrderStatus.PENDING_PAY, OrderStatus.PENDING_LAB));
        assertTrue(OrderStatus.canTransit(OrderStatus.PENDING_LAB, OrderStatus.LAB));
        assertTrue(OrderStatus.canTransit(OrderStatus.LAB, OrderStatus.PENDING_QC));
        assertTrue(OrderStatus.canTransit(OrderStatus.PENDING_QC, OrderStatus.PENDING_PICKUP));
        assertTrue(OrderStatus.canTransit(OrderStatus.PENDING_PICKUP, OrderStatus.FINISHED));
    }

    @Test
    void blocksSkippingStepsAndLeavingTerminalStates() {
        assertFalse(OrderStatus.canTransit(OrderStatus.PENDING_AUDIT, OrderStatus.LAB));
        assertFalse(OrderStatus.canTransit(OrderStatus.PENDING_LAB, OrderStatus.FINISHED));
        assertFalse(OrderStatus.canTransit(OrderStatus.FINISHED, OrderStatus.PENDING_PAY));
        assertFalse(OrderStatus.canTransit(OrderStatus.CANCELLED, OrderStatus.PENDING_AUDIT));
    }

    @Test
    void rejectsUnknownStatusCodes() {
        assertThrows(BizException.class, () -> OrderStatus.of("UNKNOWN"));
    }
}
