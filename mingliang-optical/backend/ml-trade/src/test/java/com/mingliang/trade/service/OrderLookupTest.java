package com.mingliang.trade.service;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.trade.client.MemberClient;
import com.mingliang.trade.client.OptometryClient;
import com.mingliang.trade.client.StoreClient;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.mapper.OrderAuditMapper;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderItemMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderLookupTest {
    private final OrderMainMapper orders = mock(OrderMainMapper.class);
    private final MemberClient members = mock(MemberClient.class);
    private final OptometryClient optometry = mock(OptometryClient.class);
    private final StoreClient stores = mock(StoreClient.class);
    private final OrderQueryService service = new OrderQueryService(orders, mock(OrderItemMapper.class),
            mock(OrderEventMapper.class), mock(OrderAuditMapper.class), members, optometry, stores);

    @AfterEach
    void cleanup() {
        UserContext.clear();
    }

    @Test
    void hundredOrdersUseThreeBatchesAndMaskPickupForAudit() {
        UserContext.set(new LoginUser(2L, "auditor", 1L, null, List.of("ORDER_AUDIT"), List.of(), false));
        List<OrderMain> rows = IntStream.range(0, 100).mapToObj(i -> {
            OrderMain order = new OrderMain();
            order.setMemberId(2L);
            order.setStoreId(1L);
            order.setPrescriptionId(3L);
            order.setPickupCode("secret");
            return order;
        }).toList();
        when(orders.selectList(any())).thenReturn(rows);
        when(members.displayNames(List.of(2L))).thenReturn(R.ok(Map.of(2L, "member")));
        when(stores.displayNames(List.of(1L))).thenReturn(R.ok(Map.of(1L, "store")));
        when(optometry.displayNames(List.of(3L))).thenReturn(R.ok(Map.of(3L, "rx")));
        List<OrderMain> result = service.list(null, null, null);
        assertEquals(100, result.size());
        for (var row : result) {
            assertEquals("member", row.getMemberName());
            assertEquals("store", row.getStoreName());
            assertEquals("rx", row.getPrescriptionNo());
            assertNull(row.getPickupCode());
        }
        verify(members).displayNames(List.of(2L));
        verify(stores).displayNames(List.of(1L));
        verify(optometry).displayNames(List.of(3L));
        verifyNoMoreInteractions(members, stores, optometry);
    }

    @Test
    void refusesReplacedOrExpiredPrescription() {
        var validator = new PrescriptionValidator(optometry);
        when(optometry.detail(3L)).thenReturn(R.ok(Map.of("memberId", 2L, "superseded", true)));
        assertThrows(BizException.class, () -> validator.validatePrescription(3L, 2L));
        when(optometry.detail(3L)).thenReturn(R.ok(Map.of("memberId", 2L, "validUntil", "2000-01-01")));
        assertThrows(BizException.class, () -> validator.validatePrescription(3L, 2L));
    }

    @Test
    void staffCannotQueryForeignStore() {
        UserContext.set(new LoginUser(2L, "manager", 1L, null, List.of("STORE_MGR"), List.of(), false));
        assertEquals(403, assertThrows(BizException.class, () -> service.list(null, 2L, null)).getCode());
        verifyNoInteractions(orders, members, optometry, stores);
    }
}
