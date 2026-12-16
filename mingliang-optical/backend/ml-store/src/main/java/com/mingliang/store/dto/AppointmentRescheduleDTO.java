package com.mingliang.store.dto;

import jakarta.validation.constraints.NotNull;

public record AppointmentRescheduleDTO(
        @NotNull(message = "新时段不能为空") Long slotId,
        String reason
) {
}
