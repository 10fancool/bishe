package com.mingliang.trade.dto;

import jakarta.validation.constraints.NotNull;

public record NotifyPreferenceDTO(
        @NotNull Boolean marketingEnabled,
        @NotNull Boolean appointmentReminderEnabled
) {
}
