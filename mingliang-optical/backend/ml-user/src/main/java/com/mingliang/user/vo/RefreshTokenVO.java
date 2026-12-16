package com.mingliang.user.vo;

/**
 * 刷新令牌接口的返回体。
 * 刷新不做“重新登录”，因此不回菜单树等大对象，只要新令牌和会话版本。
 */
public record RefreshTokenVO(
        String token,
        String refreshToken,
        Integer sessionVersion
) {
}
