package com.mingliang.agent.tool;

import com.mingliang.agent.client.TradeClient;
import com.mingliang.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class GetOrderProgressTool implements AgentTool {

    private final TradeClient tradeClient;

    @Override
    public String name() {
        return "get_order_progress";
    }

    @Override
    public String description() {
        return "查询某个订单的配镜进度，只返回当前状态和待处理动作。用户问“我的眼镜到哪了”“订单什么状态”时调用。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("orderNo", Map.of(
                "type", "string",
                "description", "订单号，形如 MO202611050001"));
    }

    @Override
    public List<String> required() {
        return List.of("orderNo");
    }

    @Override
    public Object invoke(Map<String, Object> args) {
        String orderNo = String.valueOf(args.get("orderNo"));
        if (!orderNo.matches("MO[0-9A-Za-z]{6,32}")) return Map.of("error", "请核对完整订单号");
        R<Map<String, Object>> response = tradeClient.orderDetail(orderNo);
        if (response == null || response.getCode() == 503) {
            return Map.of("error", "订单服务暂不可用，请稍后重试");
        }
        if (response.getCode() != 0 || response.getData() == null
                || !(response.getData().get("order") instanceof Map<?, ?> order)
                || !AgentTool.sameMember(args, order) || !orderNo.equals(order.get("orderNo"))) {
            return Map.of("error", "无法查看该订单，请核对订单号和登录账号");
        }
        Object label = response.getData().get("statusLabel");
        String action = switch (String.valueOf(order.get("pendingAction"))) {
            case "PAY" -> "支付已受理，请勿重复支付";
            case "REFUND" -> "退款处理中，请等待订单状态更新";
            default -> "";
        };
        return Map.of("statusLabel", label == null ? "待核对" : label, "pendingAction", action);
    }
}
