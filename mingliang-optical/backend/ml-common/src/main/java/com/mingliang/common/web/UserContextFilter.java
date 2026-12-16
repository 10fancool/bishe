package com.mingliang.common.web;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 从网关透传的请求头还原登录用户上下文。
 * 网关已经校验过 JWT，这里只做解析，不再验签。
 */
@Component
@Order(1)
public class UserContextFilter extends OncePerRequestFilter {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USERNAME = "X-Username";
    public static final String HEADER_STORE_ID = "X-Store-Id";
    public static final String HEADER_ROLES = "X-User-Roles";
    public static final String HEADER_RESOURCE_GRANTS = "X-Resource-Grants";
    public static final String HEADER_SESSION_ID = "X-Session-Id";
    public static final String HEADER_INTERNAL = "X-Internal-Token";

    @Value("${ml.internal-token:}")
    private String internalToken;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String userId = request.getHeader(HEADER_USER_ID);

        boolean internal = internalToken != null
                && !internalToken.isBlank()
                && internalToken.equals(request.getHeader(HEADER_INTERNAL));

        // 每个 HTTP 请求都建立上下文（即使没有用户头），这样服务层能区分
        // “浏览器/直连服务的匿名请求”（非 system，空角色会被 fail-closed 拦截）
        // 和“定时任务等真正的系统调用”（ThreadLocal 为空）。
        LoginUser user = new LoginUser();
        if (userId != null && !userId.isBlank() && !"null".equals(userId)) {
            user.setUserId(Long.valueOf(userId));
        }
        user.setUsername(request.getHeader(HEADER_USERNAME));

        String storeId = request.getHeader(HEADER_STORE_ID);
        if (storeId != null && !storeId.isBlank() && !"null".equals(storeId)) {
            user.setStoreId(Long.valueOf(storeId));
        }

        String memberId = request.getHeader("X-Member-Id");
        if (memberId != null && !memberId.isBlank() && !"null".equals(memberId)) {
            user.setMemberId(Long.valueOf(memberId));
        }

        // 网关已按 sid 校验过会话，这里只还原，供退出登录/设备管理使用
        String sessionId = request.getHeader(HEADER_SESSION_ID);
        if (sessionId != null && !sessionId.isBlank() && !"null".equals(sessionId)) {
            user.setSessionId(sessionId);
        }

        String roles = request.getHeader(HEADER_ROLES);
        List<String> roleList = (roles == null || roles.isBlank())
                ? Collections.emptyList()
                : Arrays.asList(roles.split(","));
        user.setRoles(roleList);
        String grants = request.getHeader(HEADER_RESOURCE_GRANTS);
        user.setResourceGrants(grants == null || grants.isBlank()
                ? Collections.emptyList() : Arrays.asList(grants.split(",")));
        user.setInternal(internal);

        UserContext.set(user);

        try {
            filterChain.doFilter(request, response);
        } finally {
            UserContext.clear();
        }
    }
}
