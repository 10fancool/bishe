package com.mingliang.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 顾客自助注册入参。
 *
 * 只做手机号 + 密码：短信验证码需要接入服务商（实名、付费），
 * 答辩现场一旦欠费就无法演示，因此验证码列入展望，生产环境应补上。
 */
public record RegisterDTO(
        @NotBlank(message = "手机号不能为空")
        @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
        String phone,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 32, message = "密码长度需在 8-32 位之间")
        String password,

        /** 可选，不填则按手机号后四位生成 */
        String name
) {
}
