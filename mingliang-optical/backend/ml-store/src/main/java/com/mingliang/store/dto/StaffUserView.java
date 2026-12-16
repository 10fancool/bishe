package com.mingliang.store.dto;

import java.util.List;

/**
 * 员工账号的最小视图，仅用于验光师关联校验。
 */
public record StaffUserView(
        Long id,
        String username,
        String realName,
        Long storeId,
        Long memberId,
        Integer status,
        List<String> roleCodes
) {
}
