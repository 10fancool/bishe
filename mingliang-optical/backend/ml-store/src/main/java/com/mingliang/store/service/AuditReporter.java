package com.mingliang.store.service;

import com.mingliang.common.context.UserContext;
import com.mingliang.common.web.TraceIdFilter;
import com.mingliang.store.client.AuditClient;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditReporter {
    private final AuditClient auditClient;

    public void report(String action, String detail) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("action", action);
            body.put("detail", detail);
            body.put("userId", UserContext.userId());
            body.put("username", UserContext.username());
            body.put("ip", currentIp());
            body.put("traceId", MDC.get(TraceIdFilter.TRACE_ID));
            auditClient.record(body);
        } catch (Exception e) {
            log.warn("跨店处方审计上报失败: {}", e.getMessage());
        }
    }

    private String currentIp() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) return null;
        HttpServletRequest request = attributes.getRequest();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }
}
