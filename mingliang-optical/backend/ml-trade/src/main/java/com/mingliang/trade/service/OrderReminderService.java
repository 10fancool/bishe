package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.OrderMainMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderReminderService {
    private final OrderMainMapper orderMainMapper;
    private final NotifyService notifyService;
    private final AuditReporter auditReporter;

    @Value("${ml.order.audit-timeout-minutes:1440}")
    private long auditTimeoutMinutes;

    @Value("${ml.order.pickup-reminder-days:3}")
    private long pickupReminderDays;

    /** 扫描超时未支付订单 */
    public List<OrderMain> findTimeoutOrders() {
        LocalDateTime deadline = LocalDateTime.now();
        return orderMainMapper.selectList(Wrappers.<OrderMain>lambdaQuery()
                .eq(OrderMain::getStatus, OrderStatus.PENDING_PAY.name())
                .isNull(OrderMain::getPendingAction)
                .le(OrderMain::getPayDeadline, deadline)
                .orderByAsc(OrderMain::getPayDeadline)
                .last("limit 100"));
    }

    /** 待审核超过 SLA：给顾客发一次提醒，并写审计供总部督办。 */
    public int remindOverdueAudits() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime deadline = now.minusMinutes(auditTimeoutMinutes);
        List<OrderMain> orders = orderMainMapper.selectList(Wrappers.<OrderMain>lambdaQuery()
                .eq(OrderMain::getStatus, OrderStatus.PENDING_AUDIT.name())
                .notExists("SELECT 1 FROM notify_message n WHERE n.dedupe_key=CONCAT('ORDER_AUDIT_OVERDUE:',order_main.order_no,':AUDIT_OVERDUE:订单审核超时:STORE_MGR')")
                .lt(OrderMain::getCreateTime, deadline)
                .orderByAsc(OrderMain::getCreateTime)
                .last("limit 100"));
        int sent = 0;
        for (OrderMain order : orders) {
            notifyService.push(order.getMemberId(), "订单仍在审核中",
                    "订单 " + order.getOrderNo() + " 已提交较长时间，门店仍在审核，我们会尽快处理。",
                    "ORDER", order.getOrderNo() + ":AUDIT_OVERDUE");
            notifyService.pushStaff(order.getStoreId(), List.of(STORE_MGR, ORDER_AUDIT),
                    "订单审核超时",
                    "订单 " + order.getOrderNo() + " 超过 "
                            + auditTimeoutMinutes + " 分钟仍未审核，请督办。",
                    "ORDER_AUDIT_OVERDUE", order.getOrderNo() + ":AUDIT_OVERDUE");
            auditReporter.report("ORDER_AUDIT_OVERDUE",
                    "订单 " + order.getOrderNo() + " 超过 " + auditTimeoutMinutes
                            + " 分钟仍未审核，门店 " + order.getStoreId());
            sent++;
        }
        return sent;
    }

    /** 待取镜超过提醒天数：按天提醒顾客到店取镜。 */
    public int remindPickup() {
        LocalDateTime deadline = LocalDateTime.now().minusDays(pickupReminderDays);
        List<OrderMain> orders = orderMainMapper.selectList(Wrappers.<OrderMain>lambdaQuery()
                .eq(OrderMain::getStatus, OrderStatus.PENDING_PICKUP.name())
                .notExists("SELECT 1 FROM notify_message n WHERE n.dedupe_key=CONCAT('PICKUP:',order_main.order_no,':PICKUP_REMIND:',CURDATE(),':眼镜已到店，请尽快取镜')")
                .lt(OrderMain::getArrivedTime, deadline)
                .orderByAsc(OrderMain::getArrivedTime)
                .last("limit 100"));
        int sent = 0;
        for (OrderMain order : orders) {
            String day = LocalDateTime.now().toLocalDate().toString();
            notifyService.push(order.getMemberId(), "眼镜已到店，请尽快取镜",
                    "订单 " + order.getOrderNo() + " 已到店超过 " + pickupReminderDays
                            + " 天，请携带取镜码到店取镜。",
                    "PICKUP", order.getOrderNo() + ":PICKUP_REMIND:" + day);
            sent++;
        }
        return sent;
    }

    public void remindOverdueLab() {
        var orders = orderMainMapper.selectList(Wrappers.<OrderMain>lambdaQuery()
                .in(OrderMain::getStatus, "PENDING_LAB", "LAB", "PENDING_QC")
                .lt(OrderMain::getExpectTime, LocalDateTime.now())
                .notExists("SELECT 1 FROM notify_message n WHERE n.dedupe_key=CONCAT('LAB_OVERDUE:',order_main.order_no,':加工已逾期:STORE_MGR')")
                .orderByAsc(OrderMain::getExpectTime).last("limit 100"));
        for (var order : orders) {
            notifyService.pushStaff(order.getStoreId(), List.of(STORE_MGR, LAB), "加工已逾期",
                    "订单 " + order.getOrderNo() + " 已超过预计完成时间，请核实进度。", "LAB_OVERDUE", order.getOrderNo());
        }
    }
}
