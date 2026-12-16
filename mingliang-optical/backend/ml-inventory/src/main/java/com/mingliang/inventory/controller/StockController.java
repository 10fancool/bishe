package com.mingliang.inventory.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.inventory.dto.OutboundDTO;
import com.mingliang.inventory.dto.SkuNameSyncDTO;
import com.mingliang.inventory.dto.StockBatchDTO;
import com.mingliang.inventory.dto.StockDTO;
import com.mingliang.inventory.dto.StocktakeDTO;
import com.mingliang.inventory.dto.TransferDTO;
import com.mingliang.inventory.entity.Inventory;
import com.mingliang.inventory.entity.StockLog;
import com.mingliang.inventory.mapper.InventoryMapper;
import com.mingliang.inventory.mapper.StockLogMapper;
import com.mingliang.inventory.service.StockService;
import com.mingliang.inventory.service.StockReconcileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/inventory")
@RequiredArgsConstructor
public class StockController {

    private final StockService stockService;
    private final StockReconcileService reconcileService;
    private final InventoryMapper inventoryMapper;
    private final StockLogMapper stockLogMapper;

    @GetMapping("/list")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> list(@RequestParam(required = false) Long storeId,
                     @RequestParam(required = false) String keyword,
                     @RequestParam(required = false) String state,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        Long scoped = CurrentUserGuard.resolveStore(storeId);
        var query = Wrappers.<Inventory>lambdaQuery()
                .eq(scoped != null, Inventory::getStoreId, scoped)
                // 关键字匹配商品名或 SKU 编号（MySQL 对数值列做隐式转换）
                .and(keyword != null && !keyword.isBlank(), w -> w
                        .like(Inventory::getSkuName, keyword.trim())
                        .or().like(Inventory::getSkuId, keyword.trim()))
                .orderByAsc(Inventory::getSkuId);
        // 状态筛选与前端口径一致：OUT 可用≤0；LOW 0<可用≤阈值（阈值缺省 5）；IN_STOCK 其余
        if ("OUT".equalsIgnoreCase(state)) {
            query.apply("(qty - locked) <= 0");
        } else if ("LOW".equalsIgnoreCase(state)) {
            query.apply("(qty - locked) > 0 AND (qty - locked) <= COALESCE(warn_threshold, 5)");
        } else if ("IN_STOCK".equalsIgnoreCase(state)) {
            query.apply("(qty - locked) > COALESCE(warn_threshold, 5)");
        }
        if (page != null) {
            Page<Inventory> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
            Page<Inventory> result = inventoryMapper.selectPage(p, query);
            return R.ok(PageResult.of(result.getTotal(), result.getRecords()));
        }
        return R.ok(inventoryMapper.selectList(query));
    }

    @GetMapping("/sku/{skuId}")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Inventory> detail(@PathVariable Long skuId, @RequestParam Long storeId) {
        CurrentUserGuard.checkStore(storeId);
        return R.ok(stockService.getBySku(skuId, storeId));
    }

    /** 顾客选品和员工下单前使用的轻量库存摘要。 */
    @GetMapping("/availability")
    @RequireRole({CONSUMER, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<StockAvailability>> availability(@RequestParam(required = false) Long storeId,
                                                     @RequestParam(required = false) List<Long> skuIds) {
        if (CurrentUserGuard.isConsumer() && storeId == null) {
            throw new BizException(400, "请先选择门店");
        }
        if (skuIds != null && (skuIds.isEmpty() || skuIds.size() > 100
                || skuIds.stream().anyMatch(id -> id == null || id < 1))) {
            throw new BizException(400, "一次可查询 1 至 100 个商品规格");
        }
        Long scoped = CurrentUserGuard.resolveStore(storeId);
        return R.ok(inventoryMapper.selectList(Wrappers.<Inventory>lambdaQuery()
                        .eq(scoped != null, Inventory::getStoreId, scoped)
                        .in(skuIds != null, Inventory::getSkuId, skuIds)
                        .orderByAsc(Inventory::getSkuId))
                .stream()
                .map(item -> new StockAvailability(
                        item.getSkuId(),
                        Math.max(0, item.getQty() - item.getLocked())))
                .toList());
    }

    @GetMapping("/logs")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> logs(@RequestParam(required = false) String bizNo,
                     @RequestParam(required = false) String bizType,
                     @RequestParam(required = false) Long skuId,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        Long scopedStore = CurrentUserGuard.resolveStore(null);
        var query = Wrappers.<StockLog>lambdaQuery()
                .eq(bizNo != null && !bizNo.isBlank(), StockLog::getBizNo, bizNo)
                .eq(bizType != null && !bizType.isBlank(), StockLog::getBizType, bizType)
                .eq(skuId != null, StockLog::getSkuId, skuId)
                .eq(scopedStore != null, StockLog::getStoreId, scopedStore)
                .orderByDesc(StockLog::getId);
        if (page != null) {
            Page<StockLog> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
            Page<StockLog> result = stockLogMapper.selectPage(p, query);
            return R.ok(PageResult.of(result.getTotal(), result.getRecords()));
        }
        return R.ok(stockLogMapper.selectList(query));
    }

    @PostMapping("/reserve-batch")
    public R<Void> reserveBatch(@Valid @RequestBody StockBatchDTO batch) {
        CurrentUserGuard.requireInternal();
        stockService.reserveBatch(batch);
        return R.ok();
    }

    @PostMapping("/return-batch")
    public R<Void> returnBatch(@Valid @RequestBody StockBatchDTO batch) {
        CurrentUserGuard.requireInternal();
        stockService.returnBatch(batch);
        return R.ok();
    }

    @PostMapping("/lock")
    public R<Void> lock(@Valid @RequestBody StockDTO dto) {
        CurrentUserGuard.requireInternal();
        stockService.lock(dto);
        return R.ok();
    }

    @PostMapping("/release")
    public R<Void> release(@Valid @RequestBody StockDTO dto) {
        CurrentUserGuard.requireInternal();
        stockService.release(dto);
        return R.ok();
    }

    /** 支付确认：锁定转实扣 */
    @PostMapping("/confirm")
    public R<Void> confirm(@Valid @RequestBody StockDTO dto) {
        CurrentUserGuard.requireInternal();
        stockService.confirm(dto);
        return R.ok();
    }

    /** 支付本地事务失败：回滚确认，恢复在库量与锁定量 */
    @PostMapping("/unconfirm")
    public R<Void> unconfirm(@Valid @RequestBody StockDTO dto) {
        CurrentUserGuard.requireInternal();
        stockService.unconfirm(dto);
        return R.ok();
    }

    /** 批量确认，支付时调用；库存服务内部一个事务 */
    @PostMapping("/confirm-batch")
    public R<Void> confirmBatch(@Valid @RequestBody StockBatchDTO batch) {
        CurrentUserGuard.requireInternal();
        stockService.confirmBatch(batch);
        return R.ok();
    }

    /** 批量释放，取消订单 / 超时回收时调用 */
    @PostMapping("/release-batch")
    public R<Void> releaseBatch(@Valid @RequestBody StockBatchDTO batch) {
        CurrentUserGuard.requireInternal();
        stockService.releaseBatch(batch);
        return R.ok();
    }

    /** 入库 */
    @PostMapping("/inbound")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> inbound(@Valid @RequestBody StockDTO dto) {
        stockService.inbound(dto);
        return R.ok();
    }

    /** 出库：报废/赠品/内部领用。店长只能出本店，可用量不足直接拒绝。 */
    @PostMapping("/outbound")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> outbound(@Valid @RequestBody OutboundDTO dto) {
        stockService.outbound(dto);
        return R.ok();
    }

    /** 门店间调拨：只给总部/管理员，避免门店之间自行搬运库存。 */
    @PostMapping("/transfer")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<Void> transfer(@Valid @RequestBody TransferDTO dto) {
        stockService.transfer(dto);
        return R.ok();
    }

    /** 盘点：把在库量改为实数，必须填原因，不能低于锁定量。 */
    @PostMapping("/stocktake")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> stocktake(@Valid @RequestBody StocktakeDTO dto) {
        stockService.stocktake(dto);
        return R.ok();
    }

    /** 商品资料改名后，由交易服务内部同步库存展示名。 */
    @PostMapping("/sku-name/sync")
    public R<Void> syncSkuName(@Valid @RequestBody SkuNameSyncDTO dto) {
        CurrentUserGuard.requireInternal();
        stockService.updateSkuName(dto);
        return R.ok();
    }

    /** 调整门店库存紧张预警阈值。 */
    @PostMapping("/sku/{skuId}/warn-threshold")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> warnThreshold(@PathVariable Long skuId, @RequestParam Long storeId,
                                 @RequestParam Integer threshold) {
        CurrentUserGuard.checkStore(storeId);
        if (threshold == null || threshold < 0 || threshold > 100000) {
            throw new BizException(400, "预警阈值应在 0 到 100000 之间");
        }
        Inventory inventory = stockService.getBySku(skuId, storeId);
        // 门店还没建过该 SKU 的库存行时，先入库再设阈值，不能直接空指针
        if (inventory == null) {
            throw new BizException(404, "该门店尚无此 SKU 的库存记录，请先入库后再设置预警阈值");
        }
        inventory.setWarnThreshold(threshold);
        inventoryMapper.updateById(inventory);
        return R.ok();
    }

    public record StockAvailability(Long skuId, Integer available) {
    }

    @GetMapping("/report/overview")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> overview(@RequestParam(required = false) Long storeId) {
        return R.ok(inventoryMapper.overview(CurrentUserGuard.resolveStore(storeId)));
    }

    @GetMapping("/reconciliation/issues")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> reconciliationIssues() {
        return R.ok(reconcileService.openIssues(CurrentUserGuard.resolveStore(null)));
    }
}
