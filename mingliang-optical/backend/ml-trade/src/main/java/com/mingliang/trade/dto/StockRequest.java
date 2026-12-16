package com.mingliang.trade.dto;

public record StockRequest(
        Long skuId,
        Long storeId,
        Integer qty,
        String bizNo
) {
}
