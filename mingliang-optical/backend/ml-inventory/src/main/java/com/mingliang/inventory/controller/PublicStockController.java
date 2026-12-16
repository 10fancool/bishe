package com.mingliang.inventory.controller;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.result.R;
import com.mingliang.inventory.entity.Inventory;
import com.mingliang.inventory.mapper.InventoryMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 游客态库存查询：只回答「有货 / 紧张 / 缺货」。
 *
 * 绝不返回 qty 与 locked 的具体数字——那等于把每家店的库存水位公开，
 * 同行按门店扒一遍就能算出你的铺货结构。
 */
@RestController
@RequestMapping("/inventory/public")
@RequiredArgsConstructor
public class PublicStockController {

    /** 低于该可用量视为「紧张」，用于前端提示及早下单 */
    private static final int LOW_THRESHOLD = 3;

    private final InventoryMapper inventoryMapper;

    public record BatchRequest(Long storeId, List<Long> skuIds) {
    }

    public record StockState(Long skuId, String state) {
    }

    @PostMapping("/stock-states")
    public R<List<StockState>> states(@RequestBody BatchRequest request) {
        if (request == null || request.storeId() == null
                || request.skuIds() == null || request.skuIds().isEmpty()) {
            return R.ok(List.of());
        }
        List<Long> skuIds = request.skuIds().stream().distinct().limit(100).toList();
        List<Inventory> rows = inventoryMapper.selectList(
                Wrappers.<Inventory>lambdaQuery()
                        .eq(Inventory::getStoreId, request.storeId())
                        .in(Inventory::getSkuId, skuIds));

        Map<Long, Inventory> bySku = rows.stream()
                .collect(Collectors.toMap(Inventory::getSkuId, Function.identity(), (a, b) -> a));

        List<StockState> result = new ArrayList<>();
        for (Long skuId : skuIds) {
            Inventory inv = bySku.get(skuId);
            int available = inv == null ? 0
                    : (inv.getQty() == null ? 0 : inv.getQty())
                    - (inv.getLocked() == null ? 0 : inv.getLocked());
            String state = available <= 0 ? "OUT" : available <= LOW_THRESHOLD ? "LOW" : "IN_STOCK";
            result.add(new StockState(skuId, state));
        }
        return R.ok(result);
    }
}
