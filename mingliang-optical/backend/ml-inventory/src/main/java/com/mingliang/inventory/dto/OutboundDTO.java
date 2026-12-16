package com.mingliang.inventory.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 出库：报废、赠品、内部领用等非订单出库。
 * 正常销售出库走订单的锁定/确认流程，不在这里。
 */
public record OutboundDTO(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "门店不能为空") Long storeId,
        @NotNull(message = "数量不能为空") @Min(value = 1, message = "出库数量必须大于 0") Integer qty,
        @NotBlank(message = "请填写出库原因") @Size(max = 100, message = "出库原因最多 100 字") String reason,
        /** 业务单号；不传则自动生成 */
        String bizNo
) {
}
