package com.mingliang.user.vo;

import com.mingliang.common.util.MaskUtils;
import com.mingliang.user.entity.SysResourceGrant;

import java.util.List;

public record UserAdminVO(
        Long id,
        String username,
        String realName,
        String phone,
        Long storeId,
        Long memberId,
        Integer status,
        Integer sessionVersion,
        List<RoleAssignmentVO> roles,
        List<SysResourceGrant> resourceGrants
) {

    /** 账号管理列表只展示脱敏手机号；员工档案里的真实号码不由此接口外泄。 */
    public UserAdminVO withMaskedPhone() {
        return new UserAdminVO(id, username, realName, MaskUtils.maskPhone(phone),
                storeId, memberId, status, sessionVersion, roles, resourceGrants);
    }
}
