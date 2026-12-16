package com.mingliang.user.vo;

import java.util.List;

public record LoginVO(
        String token,
        Long userId,
        String username,
        String realName,
        Long storeId,
        Long memberId,
        List<String> roles,
        List<MenuVO> menus,
        Integer sessionVersion,
        List<String> resourceGrants,
        String refreshToken,
        String sessionId
) {
}
