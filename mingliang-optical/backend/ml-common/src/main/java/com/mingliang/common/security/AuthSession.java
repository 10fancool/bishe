package com.mingliang.common.security;

import java.io.Serializable;
import java.util.List;

/**
 * 网关每次请求从用户服务读取的实时授权快照。
 * 角色、门店和会员归属不直接信任 JWT 中的历史快照。
 */
public record AuthSession(
        Long userId,
        String username,
        Long storeId,
        Long memberId,
        List<String> roles,
        int sessionVersion,
        boolean enabled,
        List<String> resourceGrants
) implements Serializable {
}
