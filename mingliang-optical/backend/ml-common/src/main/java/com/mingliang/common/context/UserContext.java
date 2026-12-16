package com.mingliang.common.context;

import java.util.Collections;
import java.util.List;

/**
 * 登录用户上下文（ThreadLocal）。
 */
public final class UserContext {

    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(LoginUser user) {
        HOLDER.set(user);
    }

    public static LoginUser get() {
        return HOLDER.get();
    }

    public static Long userId() {
        LoginUser u = HOLDER.get();
        return u == null ? null : u.getUserId();
    }

    public static Long storeId() {
        LoginUser u = HOLDER.get();
        return u == null ? null : u.getStoreId();
    }

    public static Long memberId() {
        LoginUser u = HOLDER.get();
        return u == null ? null : u.getMemberId();
    }

    public static String username() {
        LoginUser u = HOLDER.get();
        return u == null ? null : u.getUsername();
    }

    public static String sessionId() {
        LoginUser u = HOLDER.get();
        return u == null ? null : u.getSessionId();
    }

    public static List<String> roles() {
        LoginUser u = HOLDER.get();
        return u == null ? Collections.emptyList() : u.getRoles();
    }

    public static boolean hasRole(String role) {
        return roles() != null && roles().contains(role);
    }

    public static boolean isInternal() {
        LoginUser u = HOLDER.get();
        return u != null && u.isInternal();
    }

    public static List<String> resourceGrants() {
        LoginUser u = HOLDER.get();
        return u == null || u.getResourceGrants() == null
                ? Collections.emptyList() : u.getResourceGrants();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
