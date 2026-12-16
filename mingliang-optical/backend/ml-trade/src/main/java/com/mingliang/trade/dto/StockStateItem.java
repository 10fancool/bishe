package com.mingliang.trade.dto;

/** 单个 SKU 的库存三态：IN_STOCK / LOW / OUT */
public record StockStateItem(Long skuId, String state) {
}
