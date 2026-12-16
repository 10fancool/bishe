package com.mingliang.store.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AppointmentDTO(
        @NotNull(message = "会员不能为空") Long memberId,
        @NotNull(message = "门店不能为空") Long storeId,
        @NotNull(message = "验光师不能为空") Long optometristId,
        @NotNull(message = "时段不能为空") Long slotId,
        @Size(max = 64) String requestId,
        @Size(max = 16) String source,
        @Size(max = 200) String delegationReason
) {
}
