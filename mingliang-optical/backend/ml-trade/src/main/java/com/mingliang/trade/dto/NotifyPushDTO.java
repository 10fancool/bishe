package com.mingliang.trade.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record NotifyPushDTO(
        @NotNull Long memberId,
        @NotBlank @Size(max = 128) String title,
        @NotBlank @Size(max = 500) String content,
        @NotBlank @Size(max = 32) String type,
        @Size(max = 64) String bizNo
) {
}
