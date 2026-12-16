package com.mingliang.trade.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ProductSpuDTO(
        @NotBlank(message = "商品名称不能为空") String name,
        String brand,
        @NotBlank(message = "品类不能为空") String category,
        String image,
        /** 镜架卖点：Agent 讲解的依据，不能靠模型自由发挥 */
        String material,
        String frameShape,
        String faceFit,
        Integer weightG,
        /** 镜架尺寸：最小镜片直径必须用 A、DBL、框高 B */
        Integer frameWidthA,
        Integer frameBridgeDbl,
        Integer frameHeightB,
        Integer status
) {
}
