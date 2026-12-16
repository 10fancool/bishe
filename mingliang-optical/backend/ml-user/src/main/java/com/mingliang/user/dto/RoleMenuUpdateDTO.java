package com.mingliang.user.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

public record RoleMenuUpdateDTO(
        @NotNull(message = "菜单列表不能为空") List<Long> menuIds
) {
}
