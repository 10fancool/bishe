package com.mingliang.trade.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RepairCreateDTO(
        @NotNull(message = "门店不能为空") Long storeId,
        Long memberId,
        String orderNo,
        @NotBlank(message = "请选择调修问题") @Size(max = 32) String type,
        @NotBlank(message = "请描述具体问题") @Size(max = 500) String description,
        String requestId,
        String delegationReason
) {
}
