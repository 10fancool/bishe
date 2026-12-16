package com.mingliang.trade.client;

import com.mingliang.common.result.R;
import com.mingliang.trade.dto.SkuNameSyncRequest;
import com.mingliang.trade.dto.StockBatchRequest;
import com.mingliang.trade.dto.StockRequest;
import com.mingliang.trade.dto.StockStateItem;
import com.mingliang.trade.dto.StockStateRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 库存服务熔断降级：浏览商品时返回 UNKNOWN，不阻断主站；
 * 下单、支付等写操作绝不伪装成功，统一返回 503 让上层执行回滚或补偿。
 */
@Slf4j
@Component
public class InventoryClientFallbackFactory implements FallbackFactory<InventoryClient> {

    @Override
    public InventoryClient create(Throwable cause) {
        log.warn("库存服务触发降级: {}", cause == null ? "unknown" : cause.getMessage());
        return new InventoryClient() {
            @Override
            public R<Void> lock(StockRequest request) {
                return unavailable();
            }

            @Override
            public R<Void> release(StockRequest request) {
                return unavailable();
            }

            @Override
            public R<Void> confirmBatch(StockBatchRequest request) {
                return unavailable();
            }

            @Override
            public R<Void> unconfirm(StockRequest request) {
                return unavailable();
            }

            @Override
            public R<Void> releaseBatch(StockBatchRequest request) {
                return unavailable();
            }

            @Override
            public R<Void> inbound(StockRequest request) {
                return unavailable();
            }

            @Override
            public R<List<StockStateItem>> stockStates(StockStateRequest request) {
                List<StockStateItem> states = request.skuIds() == null ? List.of()
                        : request.skuIds().stream().distinct().map(id -> new StockStateItem(id, "UNKNOWN")).toList();
                return R.ok(states);
            }

            @Override
            public R<Void> syncSkuName(SkuNameSyncRequest request) {
                // 名称同步是旁路动作，降级只记录日志，不影响商品主流程
                log.warn("库存名称同步降级 skuId={}, skuName={}",
                        request == null ? null : request.skuId(),
                        request == null ? null : request.skuName());
                return R.fail(503, "库存名称同步暂不可用");
            }

            @Override
            public R<Void> reserveBatch(StockBatchRequest batch) { return unavailable(); }

            @Override
            public R<Void> returnBatch(StockBatchRequest batch) { return unavailable(); }

            private R<Void> unavailable() {
                return R.fail(503, "库存信息暂不可用，请稍后刷新");
            }
        };
    }
}
