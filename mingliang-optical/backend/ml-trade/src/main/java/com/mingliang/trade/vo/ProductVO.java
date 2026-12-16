package com.mingliang.trade.vo;

import com.mingliang.trade.entity.ProductSku;
import com.mingliang.trade.entity.ProductSpu;

import java.util.List;

public record ProductVO(
        ProductSpu spu,
        List<ProductSku> skus
) {
}
