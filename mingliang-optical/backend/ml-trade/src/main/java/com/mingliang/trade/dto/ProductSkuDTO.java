package com.mingliang.trade.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ProductSkuDTO(
        @NotNull(message = "SPU 不能为空") Long spuId,
        @NotBlank(message = "SKU 编码不能为空") String skuCode,
        String spec,
        String refractiveIndex,
        @NotNull(message = "价格不能为空") BigDecimal price,
        Integer status
) {
}
