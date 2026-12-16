package com.mingliang.common.web;

import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.security.RequireRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * 解析 @RequireRole 并校验。
 * 失败抛 BizException(403)，由 GlobalExceptionHandler 转成统一返回体。
 */
public class RoleInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        RequireRole annotation = handlerMethod.getMethodAnnotation(RequireRole.class);
        if (annotation == null) {
            annotation = handlerMethod.getBeanType().getAnnotation(RequireRole.class);
        }
        if (annotation == null) {
            return true;
        }

        // 服务间调用（网关注入的内部令牌）不代表某个自然人角色的操作。
        // 例如支付失败后交易服务回补库存调用 /inventory/inbound，透传的是顾客角色，
        // 若按角色拦截会 403，导致实扣库存永远补不回来。
        if (UserContext.isInternal()) {
            return true;
        }

        List<String> mine = UserContext.roles();
        for (String role : annotation.value()) {
            if (mine.contains(role)) {
                return true;
            }
        }
        throw new BizException(403, "无权限执行该操作");
    }
}
