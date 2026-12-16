package com.mingliang.trade.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 顾客/门店发起退款或退货。
 * 类型决定允许的订单状态：REFUND 用于已支付未取镜，RETURN 用于已完成。
 */
public record RefundRequestDTO(
        @NotBlank(message = "请选择退款或退货")
        @Pattern(regexp = "REFUND|RETURN", message = "类型只能是 REFUND 或 RETURN")
        String type,

        @NotBlank(message = "请填写退款/退货原因")
        @Size(max = 500, message = "原因最多 500 字")
        String reason
) {
}
