package com.mingliang.trade.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 商品资料改名后，推送库存服务同步展示名。
 */
public record SkuNameSyncRequest(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotBlank(message = "skuName 不能为空") String skuName
) {
}
