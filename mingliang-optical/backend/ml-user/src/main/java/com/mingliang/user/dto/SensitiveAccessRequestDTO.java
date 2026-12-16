package com.mingliang.user.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SensitiveAccessRequestDTO(
        @NotBlank String targetType,
        @NotNull Long targetId,
        @NotNull Long storeId,
        @NotBlank @Size(max = 64) String ticketNo,
        @NotBlank @Size(max = 300) String reason,
        @NotNull @Min(5) @Max(60) Integer minutes
) {
}
