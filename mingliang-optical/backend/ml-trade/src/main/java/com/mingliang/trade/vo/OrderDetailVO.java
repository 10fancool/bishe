package com.mingliang.trade.vo;

import com.mingliang.trade.entity.OrderAudit;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderItem;
import com.mingliang.trade.entity.OrderMain;

import java.util.List;

public record OrderDetailVO(
        OrderMain order,
        List<OrderItem> items,
        List<OrderEvent> events,
        String statusLabel,
        /** 订单审核记录；旧订单为空列表 */
        List<OrderAudit> audits
) {
}
