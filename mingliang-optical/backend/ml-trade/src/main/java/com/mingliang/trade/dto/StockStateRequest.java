package com.mingliang.trade.dto;

import java.util.List;

/** 批量查询门店库存三态：游客态用，不返回具体数量 */
public record StockStateRequest(Long storeId, List<Long> skuIds) {
}
