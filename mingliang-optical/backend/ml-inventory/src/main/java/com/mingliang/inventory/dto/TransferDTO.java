package com.mingliang.inventory.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 门店间调拨：调出与调入在库存服务同一个事务里完成。
 */
public record TransferDTO(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "调出门店不能为空") Long fromStoreId,
        @NotNull(message = "调入门店不能为空") Long toStoreId,
        @NotNull(message = "数量不能为空") @Min(value = 1, message = "调拨数量必须大于 0") Integer qty,
        @NotBlank(message = "请填写调拨原因") @Size(max = 100, message = "调拨原因最多 100 字") String reason,
        /** 调拨单号；不传则自动生成，两边流水共用同一个单号 */
        String bizNo
) {
}
