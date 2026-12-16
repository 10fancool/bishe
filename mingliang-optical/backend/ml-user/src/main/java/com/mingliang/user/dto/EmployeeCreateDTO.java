package com.mingliang.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 总部新增员工账号。岗位在此一并分配为永久岗位，
 * 后续可由店长按需追加最长 7 天的临时岗位。
 */
public record EmployeeCreateDTO(
        @NotBlank(message = "登录账号不能为空") @Size(max = 64, message = "登录账号不能超过 64 位")
        String username,
        @NotBlank(message = "初始密码不能为空") @Size(min = 8, max = 64, message = "密码长度需在 8-64 位")
        String password,
        @NotBlank(message = "员工姓名不能为空") @Size(max = 64, message = "员工姓名不能超过 64 字")
        String realName,
        @Size(max = 32, message = "手机号不能超过 32 位") String phone,
        @NotNull(message = "所属门店不能为空") Long storeId,
        @NotEmpty(message = "至少分配一个岗位") List<String> roleCodes
) {
}
