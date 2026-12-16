package com.mingliang.trade.service;

import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.common.web.TraceIdFilter;
import com.mingliang.trade.client.AuditClient;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 审计上报。把「谁、从哪、哪条链路」一起送到用户服务落库，便于追责。
 * 审计失败不能影响主流程，统一 try-catch。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditReporter {

    private final AuditClient auditClient;

    /**
     * 审计严格模式：普通上报失败也阻断。
     * 默认 false；关键操作请直接调用 reportRequired。
     */
    @Value("${ml.audit.strict:false}")
    private boolean strict;

    public void report(String action, String detail) {
        try {
            R<Void> result = auditClient.record(body(action, detail, false));
            if (result == null || result.getCode() != 0) {
                log.warn("审计上报失败: action={}, resp={}", action, result);
                if (strict) {
                    throw new BizException(503, "审计写入失败，操作已取消，请稍后重试");
                }
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("审计上报失败: {}", e.getMessage());
            if (strict) {
                throw new BizException(503, "审计写入失败，操作已取消，请稍后重试");
            }
        }
    }

    /**
     * 关键操作审计：订单审核/支付/取镜、退款审核。
     * 审计没写成功就抛 503，让上层事务回滚，不允许「业务改了但没留痕」。
     */
    public void reportRequired(String action, String detail) {
        R<Void> result;
        try {
            result = auditClient.record(body(action, detail, true));
        } catch (Exception e) {
            log.error("关键审计上报调用失败 action={}", action, e);
            throw new BizException(503, "审计写入失败，操作已取消，请稍后重试");
        }
        if (result == null || result.getCode() != 0) {
            log.error("关键审计上报失败 action={}, resp={}", action, result);
            throw new BizException(503, "审计写入失败，操作已取消，请稍后重试");
        }
    }

    private Map<String, Object> body(String action, String detail, boolean required) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("action", action);
        body.put("detail", detail);
        body.put("userId", UserContext.userId());
        body.put("username", currentUsername());
        body.put("ip", currentIp());
        body.put("traceId", MDC.get(TraceIdFilter.TRACE_ID));
        body.put("required", required);
        return body;
    }

    /** 有登录上下文用真实账号；内部调用（定时任务/服务间）没有上下文才记 system。 */
    private String currentUsername() {
        String username = UserContext.username();
        if (username == null || username.isBlank() || "null".equals(username)) {
            return "system";
        }
        return username;
    }

    /** 优先取网关透传的 X-Forwarded-For 第一跳，其次取直连地址；无请求上下文返回空串。 */
    private String currentIp() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return "";
        }
        HttpServletRequest request = attributes.getRequest();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        String remoteAddr = request.getRemoteAddr();
        return remoteAddr == null ? "" : remoteAddr;
    }
}
