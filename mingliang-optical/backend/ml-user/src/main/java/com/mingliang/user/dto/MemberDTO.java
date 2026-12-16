package com.mingliang.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 员工为到店顾客建档/编辑会员资料。
 * 编辑时手机号留空表示不修改（列表返回的是脱敏号码，不能回写）。
 */
public record MemberDTO(
        @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号格式不正确")
        String phone,
        @NotBlank(message = "会员姓名不能为空") @Size(max = 64, message = "会员姓名不能超过 64 字")
        String name,
        @Size(max = 32, message = "会员等级不能超过 32 字") String level,
        Long storeId
) {
}
