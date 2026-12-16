package com.mingliang.gateway.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 启动期安全自检。
 *
 * JWT 密钥与内部令牌都带有仓库内的默认值，方便本地演示，但它们等同于"公开的秘密"：
 * 任何人拿到源码即可伪造任意身份的令牌，或直接调用内部写接口。
 * 这里不直接拒绝启动（否则本地演示会起不来），但必须在启动日志里把风险说清楚，
 * 避免部署到公网时无人察觉。
 */
@Slf4j
@Component
public class SecurityConfigCheck {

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
        if (strict || production) {
            if (DEFAULT_JWT_SECRET.equals(jwtSecret) || jwtSecret == null || jwtSecret.length() < MIN_SECRET_LENGTH) {
                throw new IllegalStateException(
                        "生产环境必须通过 JWT_SECRET 提供至少 32 字节的 JWT 密钥，不能使用仓库默认值");
            }
            if (DEFAULT_INTERNAL_TOKEN.equals(internalToken) || internalToken == null || internalToken.isBlank()) {
                throw new IllegalStateException(
                        "生产环境必须通过 ML_INTERNAL_TOKEN 提供内部服务令牌，不能使用仓库默认值");
            }
        }
        if (DEFAULT_JWT_SECRET.equals(jwtSecret)) {
            log.warn("""
                    
                    ============================================================
                    [安全提醒] ml.jwt.secret 正在使用仓库默认值。
                    该值随源码公开，任何人都可以伪造管理员令牌。
                    部署或远程演示前，请设置环境变量 JWT_SECRET（长度 >= 32 字节）。
                    ============================================================""");
        } else if (jwtSecret != null && !jwtSecret.isBlank() && jwtSecret.length() < MIN_SECRET_LENGTH) {
            log.warn("[安全提醒] ml.jwt.secret 长度不足 {} 字节，HS256 签名强度不足，建议更换更长的密钥。",
                    MIN_SECRET_LENGTH);
        }

        if (DEFAULT_INTERNAL_TOKEN.equals(internalToken)) {
            log.warn("[安全提醒] ml.internal-token 正在使用仓库默认值，内部写接口（库存扣减、审计写入）可被伪造调用。"
                    + "请设置环境变量 ML_INTERNAL_TOKEN。");
        }
    }
}
