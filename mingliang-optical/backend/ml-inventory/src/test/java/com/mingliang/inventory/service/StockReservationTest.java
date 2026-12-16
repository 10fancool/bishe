package com.mingliang.inventory.service;

import com.mingliang.common.exception.BizException;
import com.mingliang.inventory.dto.StockBatchDTO;
import com.mingliang.inventory.entity.StockReservation;
import com.mingliang.inventory.mapper.InventoryMapper;
import com.mingliang.inventory.mapper.StockLogMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StockReservationTest {
    private final InventoryMapper stock = mock(InventoryMapper.class);
    private final StockLogMapper logs = mock(StockLogMapper.class);
    private final StockService service = new StockService(stock, logs);
    private final StockBatchDTO batch = new StockBatchDTO("order", List.of(
            new StockBatchDTO.Item(3L, 1L, 2), new StockBatchDTO.Item(3L, 1L, 1)));

    private void row(int units, String state) {
        when(stock.reservation("order", 1L, 3L)).thenReturn(new StockReservation("ref", units, state));
    }

    @Test
    void confirmedRetryDoesNotConsumeStockAgain() {
        row(3, "CONFIRMED");
        service.confirmBatch(batch);
        verify(stock).reservation("order", 1L, 3L);
        verifyNoMoreInteractions(stock, logs);
    }

    @Test
    void releaseBeforeReserveFencesLateRequest() {
        row(3, "RELEASED");
        service.releaseBatch(batch);
        assertThrows(BizException.class, () -> service.reserveBatch(batch));
        verify(stock, never()).lock(anyLong(), anyLong(), anyInt());
        verify(stock, never()).release(anyLong(), anyLong(), anyInt());
        verifyNoInteractions(logs);
    }

    @Test
    void releaseWithoutReservationIsRejectedInsteadOfCreatingGhostLedger() {
        when(stock.reservation("order", 1L, 3L)).thenReturn(null);

        assertThrows(BizException.class, () -> service.releaseBatch(batch));

        verify(stock, never()).claim(anyString(), anyString(), anyLong(), anyLong(),
                anyInt(), anyString(), anyInt());
        verify(stock, never()).release(anyLong(), anyLong(), anyInt());
        verifyNoInteractions(logs);
    }

    @Test
    void changedQuantityRequiresReview() {
        row(2, "RESERVED");
        assertThrows(BizException.class, () -> service.confirmBatch(batch));
        verify(stock, never()).transition(anyString(), anyString(), anyString());
    }

    @Test
    void returnRequiresConfirmedReservation() {
        row(3, "RESERVED");
        assertThrows(BizException.class, () -> service.returnBatch(batch));
        verify(stock, never()).inbound(anyLong(), anyLong(), anyInt());
    }

    @Test
    void failedConditionalBalanceUpdateFailsTransaction() {
        row(3, "RESERVED");
        when(stock.transition("ref", "RESERVED", "CONFIRMED")).thenReturn(1);
        when(stock.availableForUpdate(1L, 3L)).thenReturn(4);
        when(stock.confirm(3L, 1L, 3)).thenReturn(0);
        assertThrows(BizException.class, () -> service.confirmBatch(batch));
        verifyNoInteractions(logs);
    }

    @Test
    void overflowCannotLeaveUnfulfillableTasks() {
        StockBatchDTO bad = new StockBatchDTO("order", List.of(
                new StockBatchDTO.Item(3L, 1L, Integer.MAX_VALUE), new StockBatchDTO.Item(3L, 1L, 1)));
        assertEquals(400, assertThrows(BizException.class, () -> service.reserveBatch(bad)).getCode());
        verifyNoInteractions(stock, logs);
    }
}
