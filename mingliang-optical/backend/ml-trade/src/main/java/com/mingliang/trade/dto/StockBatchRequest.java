package com.mingliang.trade.dto;

import com.mingliang.common.exception.BizException;
import com.mingliang.trade.entity.OrderItem;

import java.util.List;

/**
 * 调用库存服务批量接口的请求体，字段与 ml-inventory 的 StockBatchDTO 对齐。
 */
public record StockBatchRequest(
        String bizNo,
        List<Item> items
) {
    public record Item(Long skuId, Long storeId, Integer qty) {
    }

    public static StockBatchRequest of(String orderNo, Long storeId,
                                       List<OrderItem> lines) {
        if (lines.isEmpty()) throw new BizException(409, "订单缺少商品明细");
        return new StockBatchRequest(orderNo, lines.stream()
                .map(i -> new Item(i.getSkuId(), storeId, i.getQty())).toList());
    }
}
