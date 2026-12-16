package com.mingliang.store.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * 验光师新增/编辑入参。
 */
public record OptometristDTO(
        @NotNull(message = "门店不能为空") Long storeId,
        @NotBlank(message = "姓名不能为空") String name,
        String phone,
        String gender,
        String title,
        String certNo,
        Integer years,
        String tags,
        String intro,
        LocalDate hireDate,
        Integer status,
        /** 关联员工登录账号；为空表示不关联 */
        Long userId
) {
}
