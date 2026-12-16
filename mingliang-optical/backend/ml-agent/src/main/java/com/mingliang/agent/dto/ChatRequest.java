package com.mingliang.agent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;

public record ChatRequest(
        @Size(max = 64) String sessionId,
        @NotBlank(message = "问题不能为空") @Size(max = 500) String message,
        @Positive Long memberId,
        @Positive Long storeId,
        @Positive Long spuId,
        @Positive Long recordId,
        LocalDate date
) {
}
