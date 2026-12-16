package com.mingliang.inventory.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 盘点：把在库数量直接改成盘点实数。
 * 实数不能小于当前锁定量，否则已售出的货会被“盘”回来。
 */
public record StocktakeDTO(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "门店不能为空") Long storeId,
        @NotNull(message = "盘点数量不能为空") @Min(value = 0, message = "盘点数量不能为负数") Integer actualQty,
        @NotBlank(message = "请填写盘点原因") @Size(max = 100, message = "盘点原因最多 100 字") String reason,
        /** 盘点单号；不传则自动生成 */
        String bizNo
) {
}
