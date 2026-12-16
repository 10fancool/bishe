package com.mingliang.trade.service;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.trade.entity.LabOrder;
import com.mingliang.trade.entity.LabProcessNode;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.LabOrderMapper;
import com.mingliang.trade.mapper.LabProcessNodeMapper;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 加工流转与订单状态机联动。
 * 重点覆盖审计发现的问题：seq6 不能绕过状态机、人工提前推进后订单不能卡死。
 */
@ExtendWith(MockitoExtension.class)
class LabServiceTest {

    private static final String LAB_NO = "LB20260101000001";
    private static final String ORDER_NO = "ORD20260101000001";

    @Mock
    private LabOrderMapper labOrderMapper;

    @Mock
    private LabProcessNodeMapper nodeMapper;

    @Mock
    private OrderMainMapper orderMainMapper;

    @Mock
    private OrderEventMapper eventMapper;

    @Mock
    private NotifyService notifyService;

    @Mock
    private AuditReporter auditReporter;

    private final List<LabProcessNode> nodes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        for (int i = 1; i <= LabService.NODES.length; i++) {
            LabProcessNode node = new LabProcessNode();
            node.setLabNo(LAB_NO);
            node.setNodeCode(LabService.NODES[i - 1][0]);
            node.setNodeName(LabService.NODES[i - 1][1]);
            node.setSeq(i);
            node.setStatus("PENDING");
            nodes.add(node);
        }
        // 兼岗账号（验光/加工/质检）：既推进普通工序，也能完成质检节点
        UserContext.set(new LoginUser(3L, "opto01", 1L, null,
                List.of("LAB", "QC"), List.of(), false));
    }

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void sixLabStepsDriveOrderToPendingPickup() {
        LabOrder lab = lab(0);
        OrderMain order = order(OrderStatus.PENDING_LAB);
        stubLabAndOrder(lab, order);
        when(nodeMapper.selectOne(any())).thenReturn(
                nodes.get(0), nodes.get(1), nodes.get(2), nodes.get(3), nodes.get(4), nodes.get(5));
        org.mockito.Mockito.doAnswer(invocation -> {
            order.setStatus(((OrderMain) invocation.getArgument(1)).getStatus());
            return null;
        }).when(orderMainMapper).change(any(), any());

        LabService service = service();
        for (int i = 0; i < LabService.NODES.length; i++) {
            service.advance(LAB_NO, "lab01");
        }

        assertEquals("DONE", lab.getStatus());
        assertEquals(LabService.NODES.length, lab.getCurrentSeq());
        assertEquals(OrderStatus.PENDING_PICKUP.name(), order.getStatus());

        ArgumentCaptor<OrderEvent> events = ArgumentCaptor.forClass(OrderEvent.class);
        verify(eventMapper, times(3)).insert(events.capture());
        List<OrderEvent> recorded = events.getAllValues();
        assertEquals(OrderStatus.PENDING_LAB.name(), recorded.get(0).getFromStatus());
        assertEquals(OrderStatus.LAB.name(), recorded.get(0).getToStatus());
        assertEquals(OrderStatus.LAB.name(), recorded.get(1).getFromStatus());
        assertEquals(OrderStatus.PENDING_QC.name(), recorded.get(1).getToStatus());
        assertEquals(OrderStatus.PENDING_QC.name(), recorded.get(2).getFromStatus());
        assertEquals(OrderStatus.PENDING_PICKUP.name(), recorded.get(2).getToStatus());

        verify(notifyService, times(1)).push(eq(9L), anyString(), anyString(), eq("PICKUP"), eq(ORDER_NO));
    }

    @Test
    void arriveStepStillFinishesWhenOrderWasManuallyMovedToPendingQc() {
        LabOrder lab = lab(5);
        OrderMain order = order(OrderStatus.PENDING_QC);
        stubLabAndOrder(lab, order);
        when(nodeMapper.selectOne(any())).thenReturn(nodes.get(5));
        org.mockito.Mockito.doAnswer(invocation -> {
            order.setStatus(((OrderMain) invocation.getArgument(1)).getStatus());
            return null;
        }).when(orderMainMapper).change(any(), any());

        service().advance(LAB_NO, "lab01");

        assertEquals("DONE", lab.getStatus());
        assertEquals(OrderStatus.PENDING_PICKUP.name(), order.getStatus());
        ArgumentCaptor<OrderEvent> events = ArgumentCaptor.forClass(OrderEvent.class);
        verify(eventMapper).insert(events.capture());
        assertEquals(OrderStatus.PENDING_QC.name(), events.getValue().getFromStatus());
        assertEquals(OrderStatus.PENDING_PICKUP.name(), events.getValue().getToStatus());
    }

    @Test
    void arriveStepIsIdempotentWhenOrderAlreadyPendingPickup() {
        LabOrder lab = lab(5);
        OrderMain order = order(OrderStatus.PENDING_PICKUP);
        stubLabAndOrder(lab, order);
        when(nodeMapper.selectOne(any())).thenReturn(nodes.get(5));

        assertDoesNotThrow(() -> {
            service().advance(LAB_NO, "lab01");
        });

        assertEquals(OrderStatus.PENDING_PICKUP.name(), order.getStatus());
        verify(eventMapper, never()).insert(any(OrderEvent.class));
        verify(notifyService, never()).push(any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void illegalOrderTransitionThrowsBizException() {
        LabOrder lab = lab(0);
        OrderMain order = order(OrderStatus.PENDING_PAY);
        stubLabAndOrder(lab, order);

        assertThrows(BizException.class, () -> service().advance(LAB_NO, "lab01"));
        verify(eventMapper, never()).insert(any(OrderEvent.class));
    }

    @Test
    void labStepTransitionsAllRespectOrderStateMachine() {
        for (int seq = 1; seq <= LabService.NODES.length; seq++) {
            OrderStatus from = LabService.orderStatusBefore(seq);
            OrderStatus to = LabService.orderStatusAfter(seq);
            if (from == null) {
                assertNull(to);
            } else {
                assertTrue(OrderStatus.canTransit(from, to),
                        "工序 " + seq + " 的流转 " + from + " -> " + to + " 不被状态机允许");
            }
        }
    }

    @Test
    void labTechnicianCannotCompleteQcNode() {
        UserContext.set(new LoginUser(5L, "lab01", 1L, null, List.of("LAB"), List.of(), false));
        LabOrder lab = lab(3); // next = seq4 质检节点
        when(labOrderMapper.selectOne(any())).thenReturn(lab);
        when(orderMainMapper.lock(ORDER_NO)).thenReturn(order(OrderStatus.LAB));
        when(nodeMapper.selectOne(any())).thenReturn(nodes.get(3));

        BizException error = assertThrows(BizException.class,
                () -> service().advance(LAB_NO, "lab01"));

        assertEquals(403, error.getCode());
        verify(nodeMapper, never()).updateById(any(LabProcessNode.class));
    }

    @Test
    void qcInspectorCannotAdvanceAssemblyNode() {
        UserContext.set(new LoginUser(6L, "qc01", 1L, null, List.of("QC"), List.of(), false));
        LabOrder lab = lab(0); // next = seq1 选片节点
        when(labOrderMapper.selectOne(any())).thenReturn(lab);
        when(orderMainMapper.lock(ORDER_NO)).thenReturn(order(OrderStatus.LAB));
        when(nodeMapper.selectOne(any())).thenReturn(nodes.get(0));

        BizException error = assertThrows(BizException.class,
                () -> service().advance(LAB_NO, "qc01"));

        assertEquals(403, error.getCode());
        verify(nodeMapper, never()).updateById(any(LabProcessNode.class));
    }

    @Test
    void qcInspectorCanAdvancePackAfterQc() {
        UserContext.set(new LoginUser(6L, "qc01", 1L, null, List.of("QC"), List.of(), false));
        LabOrder lab = lab(4); // next = seq5 包装
        when(labOrderMapper.selectOne(any())).thenReturn(lab);
        when(orderMainMapper.lock(ORDER_NO)).thenReturn(order(OrderStatus.LAB));
        when(nodeMapper.selectOne(any())).thenReturn(nodes.get(4));

        LabProcessNode result = service().advance(LAB_NO, "qc01");

        assertEquals("DONE", result.getStatus());
        assertEquals(5, lab.getCurrentSeq());
        verify(nodeMapper).updateById(nodes.get(4));
        verify(eventMapper, never()).insert(any(OrderEvent.class));
    }

    private void stubLabAndOrder(LabOrder lab, OrderMain order) {
        when(labOrderMapper.selectOne(any())).thenReturn(lab);
        when(orderMainMapper.lock(ORDER_NO)).thenReturn(order);
        if (order.getStatus().equals("PENDING_PAY")) return;
        when(orderMainMapper.selectOne(any())).thenReturn(order);
    }

    private LabService service() {
        return new LabService(labOrderMapper, nodeMapper, orderMainMapper, eventMapper,
                notifyService, auditReporter);
    }

    private LabOrder lab(int currentSeq) {
        LabOrder lab = new LabOrder();
        lab.setId(1L);
        lab.setLabNo(LAB_NO);
        lab.setOrderNo(ORDER_NO);
        lab.setStoreId(1L);
        lab.setMemberId(9L);
        lab.setCurrentSeq(currentSeq);
        lab.setStatus("PROCESSING");
        return lab;
    }

    private OrderMain order(OrderStatus status) {
        OrderMain order = new OrderMain();
        order.setId(100L);
        order.setOrderNo(ORDER_NO);
        order.setMemberId(9L);
        order.setStatus(status.name());
        return order;
    }
}
