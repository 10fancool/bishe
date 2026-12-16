package com.mingliang.user.dto;

import jakarta.validation.constraints.NotBlank;

public record RefreshTokenDTO(
        @NotBlank(message = "刷新令牌不能为空") String refreshToken
) {
}
