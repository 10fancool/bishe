package com.mingliang.trade.service;

import com.mingliang.trade.entity.OrderMain;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 超时未支付订单的回收。
 * 不引入 XXL-Job / MQ，用 Spring 自带的 @Scheduled 做兜底，
 * 单机部署下够用；多点部署时需要换成分布式调度（论文里作为局限性写一句）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderRecycleService {

    private final OrderReminderService reminders;
    private final OrderService orderService;

    /** 默认每 5 分钟扫一次，可在 application.yml 调整 */
    @Scheduled(fixedDelayString = "${ml.order.recycle-interval-ms:300000}", initialDelayString = "${ml.order.recycle-initial-ms:60000}")
    public void recycleTimeoutOrders() {
        List<OrderMain> orders;
        try {
            orders = reminders.findTimeoutOrders();
        } catch (Exception e) {
            log.error("扫描超时订单失败", e);
            return;
        }
        if (orders.isEmpty()) {
            return;
        }

        int ok = 0;
        for (OrderMain order : orders) {
            try {
                orderService.cancelByTimeout(order.getOrderNo());
                ok++;
            } catch (Exception e) {
                log.error("超时取消失败 orderNo={}", order.getOrderNo(), e);
            }
        }
        log.info("超时订单回收完成：扫描 {} 单，成功 {} 单", orders.size(), ok);
    }

    /** 审核/取镜提醒：默认每 6 小时一次，避免和 5 分钟回收任务一起刷审计。 */
    @Scheduled(fixedDelayString = "${ml.order.reminder-interval-ms:21600000}", initialDelay = 120000)
    public void remindOrders() {
        try {
            int auditReminders = reminders.remindOverdueAudits();
            if (auditReminders > 0) {
                log.info("待审核超时提醒：{} 单", auditReminders);
            }
        } catch (Exception e) {
            log.error("待审核超时提醒失败", e);
        }
        try {
            reminders.remindOverdueLab();
        } catch (Exception e) {
            log.error("加工逾期提醒失败", e);
        }
        try {
            int pickupReminders = reminders.remindPickup();
            if (pickupReminders > 0) {
                log.info("待取镜提醒：{} 单", pickupReminders);
            }
        } catch (Exception e) {
            log.error("待取镜提醒失败", e);
        }
    }
}
