package com.mingliang.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

/**
 * JWT 工具。网关校验、用户服务签发共用。
 * 注意：secret 长度必须 >= 32 字节，否则 HS256 会抛 WeakKeyException。
 */
public final class JwtUtils {

    private JwtUtils() {
    }

    public static String create(Long userId, String username, Long storeId, Long memberId,
                                List<String> roles, String secret, long expireSeconds) {
        return create(userId, username, storeId, memberId, roles, 0, secret, expireSeconds);
    }

    public static String create(Long userId, String username, Long storeId, Long memberId,
                                List<String> roles, int sessionVersion,
                                String secret, long expireSeconds) {
        return create(userId, username, storeId, memberId, roles, sessionVersion,
                null, secret, expireSeconds);
    }

    public static String create(Long userId, String username, Long storeId, Long memberId,
                                List<String> roles, int sessionVersion, String sessionKey,
                                String secret, long expireSeconds) {
        SecretKey key = secretKey(secret);
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("storeId", storeId)
                .claim("memberId", memberId)
                .claim("roles", roles)
                .claim("sessionVersion", sessionVersion)
                .claim("sid", sessionKey)
                .issuedAt(new Date(now))
                .expiration(new Date(now + expireSeconds * 1000L))
                .signWith(key)
                .compact();
    }

    public static Claims parse(String token, String secret) {
        return Jwts.parser()
                .verifyWith(secretKey(secret))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private static SecretKey secretKey(String secret) {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }
}
