package com.mingliang.inventory.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 批量库存操作。支付确认、取消释放都用批量接口，
 * 保证一次请求内多条 sku 在库存服务侧要么全成、要么全不成。
 */
public record StockBatchDTO(
        @NotBlank String bizNo,
        @NotEmpty(message = "明细不能为空") @Valid List<@NotNull Item> items
) {
    public record Item(
            @NotNull Long skuId,
            @NotNull Long storeId,
            @NotNull @Min(value = 1, message = "数量必须大于 0") Integer qty
    ) {
    }
}
