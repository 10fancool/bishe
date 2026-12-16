package com.mingliang.common.security;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 生产环境安全自检：默认 JWT/内部令牌随源码公开，等同于没有密钥。
 * 本地演示允许默认值；生产 profile 或显式 ml.security.strict=true 时直接拒绝启动。
 */
@Component
public class SecurityStartupCheck {

    private static final String DEFAULT_JWT_SECRET = "mingliang-optical-jwt-secret-key-change-me-2026";
    private static final String DEFAULT_INTERNAL_TOKEN = "mingliang-internal-dev-token-change-me";
    private static final int MIN_SECRET_LENGTH = 32;

    @Value("${ml.jwt.secret:}")
    private String jwtSecret;

    @Value("${ml.internal-token:}")
    private String internalToken;

    @Value("${ml.security.strict:false}")
    private boolean strict;

    @Value("${spring.profiles.active:}")
    private String profiles;

    @PostConstruct
    public void check() {
        boolean production = profiles != null
                && (profiles.toLowerCase().contains("prod") || profiles.toLowerCase().contains("production"));
        if (!strict && !production) {
            return;
        }
        if (DEFAULT_JWT_SECRET.equals(jwtSecret) || jwtSecret == null || jwtSecret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "生产环境必须通过 JWT_SECRET 提供至少 32 字节的 JWT 密钥，不能使用仓库默认值");
        }
        if (DEFAULT_INTERNAL_TOKEN.equals(internalToken) || internalToken == null || internalToken.isBlank()) {
            throw new IllegalStateException(
                    "生产环境必须通过 ML_INTERNAL_TOKEN 提供内部服务令牌，不能使用仓库默认值");
        }
    }
}
