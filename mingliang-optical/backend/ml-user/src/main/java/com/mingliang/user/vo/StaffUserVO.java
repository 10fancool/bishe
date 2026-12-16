package com.mingliang.user.vo;

import java.util.List;

/**
 * 内部服务查询员工账号的最小信息，供门店服务校验验光师关联账号。
 * 不包含手机号、密码等敏感字段。
 */
public record StaffUserVO(
        Long id,
        String username,
        String realName,
        Long storeId,
        Long memberId,
        Integer status,
        List<String> roleCodes
) {
}
