package com.mingliang.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.exception.BizException;
import com.mingliang.user.entity.SysUser;
import com.mingliang.user.entity.SysUserSession;
import com.mingliang.user.mapper.SysUserSessionMapper;
import com.mingliang.user.vo.SessionVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserSessionService {

    private static final int SESSION_DAYS = 30;
    private static final int TOUCH_INTERVAL_MINUTES = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SysUserSessionMapper sessionMapper;

    @Transactional(rollbackFor = Exception.class)
    public SessionTokens create(SysUser user) {
        String sessionKey = UUID.randomUUID().toString().replace("-", "");
        String refreshToken = randomToken();
        LocalDateTime now = LocalDateTime.now();
        SysUserSession session = new SysUserSession();
        session.setUserId(user.getId());
        session.setSessionKey(sessionKey);
        session.setRefreshTokenHash(hash(refreshToken));
        session.setDeviceName(deviceName());
        session.setIp(clientIp());
        session.setUserAgent(truncate(userAgent(), 255));
        session.setCreateTime(now);
        session.setLastSeenTime(now);
        session.setExpireTime(now.plusDays(SESSION_DAYS));
        session.setRevoked(0);
        sessionMapper.insert(session);
        return new SessionTokens(sessionKey, refreshToken);
    }

    public boolean validate(Long userId, String sessionKey) {
        if (userId == null || sessionKey == null || sessionKey.isBlank()) {
            return false;
        }
        SysUserSession session = sessionMapper.selectOne(Wrappers.<SysUserSession>lambdaQuery()
                .eq(SysUserSession::getUserId, userId)
                .eq(SysUserSession::getSessionKey, sessionKey)
                .eq(SysUserSession::getRevoked, 0)
                .gt(SysUserSession::getExpireTime, LocalDateTime.now())
                .last("limit 1"));
        if (session == null) {
            return false;
        }
        touch(session);
        return true;
    }

    /**
     * 更新“最近活动”。每个请求都写库代价太高，按 5 分钟节流；
     * 设备列表上的“最近活动”仍能相对准确地反映活跃时间。
     */
    private void touch(SysUserSession session) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime lastSeen = session.getLastSeenTime();
        if (lastSeen != null && lastSeen.isAfter(now.minusMinutes(TOUCH_INTERVAL_MINUTES))) {
            return;
        }
        sessionMapper.update(null, Wrappers.<SysUserSession>lambdaUpdate()
                .eq(SysUserSession::getId, session.getId())
                .set(SysUserSession::getLastSeenTime, now));
    }

    @Transactional(rollbackFor = Exception.class)
    public RefreshResult refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BizException(401, "刷新令牌不能为空");
        }
        SysUserSession session = sessionMapper.selectOne(Wrappers.<SysUserSession>lambdaQuery()
                .eq(SysUserSession::getRefreshTokenHash, hash(refreshToken))
                .eq(SysUserSession::getRevoked, 0)
                .gt(SysUserSession::getExpireTime, LocalDateTime.now())
                .last("limit 1"));
        if (session == null) {
            throw new BizException(401, "刷新令牌已失效，请重新登录");
        }
        String newRefreshToken = randomToken();
        int updated = sessionMapper.update(null, Wrappers.<SysUserSession>lambdaUpdate()
                .eq(SysUserSession::getId, session.getId())
                .eq(SysUserSession::getRefreshTokenHash, hash(refreshToken))
                .eq(SysUserSession::getRevoked, 0)
                .gt(SysUserSession::getExpireTime, LocalDateTime.now())
                .set(SysUserSession::getRefreshTokenHash, hash(newRefreshToken))
                .set(SysUserSession::getLastSeenTime, LocalDateTime.now()));
        if (updated != 1) throw new BizException(401, "刷新令牌已失效，请重新登录");
        return new RefreshResult(session.getUserId(), session.getSessionKey(), newRefreshToken);
    }

    public List<SessionVO> list(Long userId, String currentSessionKey) {
        return sessionMapper.selectList(Wrappers.<SysUserSession>lambdaQuery()
                        .eq(SysUserSession::getUserId, userId)
                        .eq(SysUserSession::getRevoked, 0)
                        .gt(SysUserSession::getExpireTime, LocalDateTime.now())
                        .orderByDesc(SysUserSession::getLastSeenTime)
                        .orderByDesc(SysUserSession::getId))
                .stream()
                .map(session -> new SessionVO(
                        session.getId(),
                        session.getDeviceName(),
                        session.getIp(),
                        session.getCreateTime(),
                        session.getLastSeenTime(),
                        session.getExpireTime(),
                        session.getSessionKey().equals(currentSessionKey)))
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long userId, Long sessionId) {
        SysUserSession session = sessionMapper.selectById(sessionId);
        if (session == null || !userId.equals(session.getUserId())) {
            throw new BizException("会话不存在");
        }
        if (session.getRevoked() != null && session.getRevoked() == 1) {
            return;
        }
        session.setRevoked(1);
        sessionMapper.updateById(session);
    }

    /** 退出登录：按 sid 撤销当前设备，不需要前端知道会话主键。 */
    @Transactional(rollbackFor = Exception.class)
    public void revokeBySessionKey(Long userId, String sessionKey) {
        sessionMapper.update(null, Wrappers.<SysUserSession>lambdaUpdate()
                .eq(SysUserSession::getUserId, userId)
                .eq(SysUserSession::getSessionKey, sessionKey)
                .eq(SysUserSession::getRevoked, 0)
                .set(SysUserSession::getRevoked, 1));
    }

    @Transactional(rollbackFor = Exception.class)
    public void revokeOthers(Long userId, String currentSessionKey) {
        sessionMapper.update(null, Wrappers.<SysUserSession>lambdaUpdate()
                .eq(SysUserSession::getUserId, userId)
                .eq(SysUserSession::getRevoked, 0)
                .ne(currentSessionKey != null && !currentSessionKey.isBlank(),
                        SysUserSession::getSessionKey, currentSessionKey)
                .set(SysUserSession::getRevoked, 1));
    }

    @Transactional(rollbackFor = Exception.class)
    public void revokeAll(Long userId) {
        sessionMapper.update(null, Wrappers.<SysUserSession>lambdaUpdate()
                .eq(SysUserSession::getUserId, userId)
                .eq(SysUserSession::getRevoked, 0)
                .set(SysUserSession::getRevoked, 1));
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("会话令牌摘要失败", e);
        }
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }

    private String deviceName() {
        String ua = userAgent();
        if (ua == null) {
            return "未知设备";
        }
        String browser = ua.contains("Edg/") ? "Edge"
                : ua.contains("Chrome/") ? "Chrome"
                : ua.contains("Firefox/") ? "Firefox"
                : ua.contains("Safari/") ? "Safari"
                : "浏览器";
        String os = ua.contains("Windows") ? "Windows"
                : ua.contains("Mac OS") ? "macOS"
                : ua.contains("Android") ? "Android"
                : ua.contains("iPhone") || ua.contains("iPad") ? "iOS"
                : "未知系统";
        return browser + " · " + os;
    }

    private String userAgent() {
        HttpServletRequest request = currentRequest();
        return request == null ? null : request.getHeader("User-Agent");
    }

    private String clientIp() {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    public record SessionTokens(String sessionKey, String refreshToken) {
    }

    public record RefreshResult(Long userId, String sessionKey, String refreshToken) {
    }
}
