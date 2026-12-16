package com.mingliang.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 商品资料改名后，内部同步库存展示名。
 */
public record SkuNameSyncDTO(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotBlank(message = "skuName 不能为空") String skuName
) {
}
