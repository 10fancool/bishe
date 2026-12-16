package com.mingliang.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record ResourceGrantDTO(
        @NotBlank(message = "权限动作不能为空") String permission,
        @NotBlank(message = "资源类型不能为空") String resourceType,
        @NotNull(message = "业务单据不能为空") Long resourceId,
        Long storeId,
        @NotNull(message = "到期时间不能为空") LocalDateTime expireAt,
        @NotBlank(message = "请填写授权依据") @Size(max = 200) String reason
) {
}
