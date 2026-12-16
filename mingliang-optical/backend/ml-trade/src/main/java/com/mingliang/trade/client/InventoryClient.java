package com.mingliang.trade.client;

import com.mingliang.common.result.R;
import com.mingliang.trade.dto.SkuNameSyncRequest;
import com.mingliang.trade.dto.StockBatchRequest;
import com.mingliang.trade.dto.StockRequest;
import com.mingliang.trade.dto.StockStateItem;
import com.mingliang.trade.dto.StockStateRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;

/**
 * 调用库存服务。只做同步调用，失败由上层回滚/补偿。
 */
@FeignClient(name = "ml-inventory", path = "/inventory", fallbackFactory = InventoryClientFallbackFactory.class)
public interface InventoryClient {

    @PostMapping("/lock")
    R<Void> lock(@RequestBody StockRequest request);

    @PostMapping("/release")
    R<Void> release(@RequestBody StockRequest request);

    /** 支付确认：锁定转实扣 */
    @PostMapping("/confirm-batch")
    R<Void> confirmBatch(@RequestBody StockBatchRequest request);

    /** 支付本地失败：回滚确认，恢复在库量与锁定量 */
    @PostMapping("/unconfirm")
    R<Void> unconfirm(@RequestBody StockRequest request);

    /** 取消/超时：释放占用 */
    @PostMapping("/release-batch")
    R<Void> releaseBatch(@RequestBody StockBatchRequest request);

    /** 入库：用于本地落库失败时的库存回补 */
    @PostMapping("/inbound")
    R<Void> inbound(@RequestBody StockRequest request);

    /** 游客态批量查询库存三态（不含具体数量） */
    @PostMapping("/public/stock-states")
    R<List<StockStateItem>> stockStates(@RequestBody StockStateRequest request);

    /** 商品资料改名后同步库存展示名 */
    @PostMapping("/sku-name/sync")
    R<Void> syncSkuName(@RequestBody SkuNameSyncRequest request);

    @PostMapping("/reserve-batch")
    R<Void> reserveBatch(@RequestBody StockBatchRequest batch);

    @PostMapping("/return-batch")
    R<Void> returnBatch(@RequestBody StockBatchRequest batch);
}
