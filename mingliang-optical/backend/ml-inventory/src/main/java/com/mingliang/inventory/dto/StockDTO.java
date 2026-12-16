package com.mingliang.inventory.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record StockDTO(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "门店不能为空") Long storeId,
        @NotNull(message = "数量不能为空") @Min(value = 1, message = "数量必须大于 0") Integer qty,
        String bizNo,
        /** 仅入库时使用：门店首次建库存行时写入 SKU 名称 */
        String skuName
) {
    public StockDTO(Long skuId, Long storeId, Integer qty, String bizNo) {
        this(skuId, storeId, qty, bizNo, null);
    }
}
