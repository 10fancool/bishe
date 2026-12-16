package com.mingliang.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record RoleGrantDTO(
        @NotBlank(message = "角色不能为空") String roleCode,
        @NotNull(message = "授权到期时间不能为空") LocalDateTime expireAt,
        @NotBlank(message = "请填写授权依据") @Size(max = 200, message = "授权依据不能超过 200 字")
        String reason
) {
}
