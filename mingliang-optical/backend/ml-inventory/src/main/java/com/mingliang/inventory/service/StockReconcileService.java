package com.mingliang.inventory.service;

import com.mingliang.inventory.mapper.InventoryMapper;
import com.mingliang.inventory.mapper.StockReconciliationIssueMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 预占只有订单事务提交的释放任务才能取消。超龄仅触发核查，绝不据此扣减其他订单的占用。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockReconcileService {
    private final InventoryMapper inventoryMapper;
    private final StockReconciliationIssueMapper issueMapper;

    @Scheduled(fixedDelayString = "${ml.inventory.reconcile-interval-ms:600000}", initialDelay = 90000)
    @Transactional(rollbackFor = Exception.class)
    public void reconcile() {
        LocalDateTime runAt = LocalDateTime.now();
        List<Map<String, Object>> mismatches = inventoryMapper.stockMismatches();
        for (var row : mismatches) {
            Long storeId = number(row.get("storeId"));
            Long skuId = number(row.get("skuId"));
            issueMapper.upsert(
                    "STOCK_MISMATCH:" + storeId + ":" + skuId,
                    "STOCK_MISMATCH", storeId, skuId, null,
                    "qty=" + row.get("qty") + ", locked=" + row.get("locked")
                            + ", legacyLocked=" + row.get("legacyLocked")
                            + ", reserved=" + row.get("reserved"),
                    runAt);
        }
        int expired = 0;
        for (var row : inventoryMapper.overdueReservations()) {
            String orderNo = String.valueOf(row.get("orderNo"));
            issueMapper.upsert(
                    "OVERDUE_RESERVATION:" + row.get("reservationNo"),
                    "OVERDUE_RESERVATION", number(row.get("storeId")), number(row.get("skuId")),
                    orderNo, "quantity=" + row.get("quantity") + ", expireTime=" + row.get("expireTime"),
                    runAt);
            expired++;
        }
        issueMapper.resolveStale(runAt);
        if (!mismatches.isEmpty()) {
            log.error("预占与库存不平，共 {} 项，已登记待处理记录", mismatches.size());
        }
        if (expired > 0) {
            log.warn("超过复查时间的订单预占共 {} 项，等待交易侧审核、支付或取消", expired);
        }
    }

    public List<Map<String, Object>> openIssues(Long storeId) {
        return issueMapper.open(storeId);
    }

    private Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
