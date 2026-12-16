package com.mingliang.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.web.TraceIdFilter;
import com.mingliang.user.entity.AuditLog;
import com.mingliang.user.mapper.AuditLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogMapper auditLogMapper;

    /**
     * 审计严格模式：打开后连普通操作也不允许静默丢审计。
     * 默认 false，避免演示/本地环境因为审计库抖动把登录等普通操作全部拦死。
     */
    @Value("${ml.audit.strict:false}")
    private boolean strict;

    /** 普通操作：写审计失败只告警，不阻断业务（严格模式下才抛错）。 */
    public void record(Long userId, String username, String action, String detail) {
        record(userId, username, action, detail, currentIp(), MDC.get(TraceIdFilter.TRACE_ID));
    }

    /** ip 与 traceId 由调用方带上，便于把一次请求的操作与日志链路对齐。 */
    public void record(Long userId, String username, String action, String detail,
                       String ip, String traceId) {
        try {
            insert(userId, username, action, detail, ip, traceId);
        } catch (Exception e) {
            log.warn("写审计日志失败: {}", e.getMessage());
            if (strict) {
                throw new BizException(503, "审计写入失败，操作已取消，请稍后重试");
            }
        }
    }

    /**
     * 关键操作审计：订单审核/支付/取镜、退款审核、权限与账号变更、敏感访问审批、积分人工调整。
     *
     * 与 record() 的差别是失败必须抛错，让上层事务回滚——
     * 关键操作不能出现「业务改了但审计没留痕」。
     */
    public void recordRequired(Long userId, String username, String action, String detail) {
        recordRequired(userId, username, action, detail, currentIp(), MDC.get(TraceIdFilter.TRACE_ID));
    }

    public void recordRequired(Long userId, String username, String action, String detail,
                               String ip, String traceId) {
        try {
            insert(userId, username, action, detail, ip, traceId);
        } catch (Exception e) {
            log.error("关键审计写入失败，操作已阻断 action={}, userId={}", action, userId, e);
            throw new BizException(503, "审计写入失败，操作已取消，请稍后重试");
        }
    }

    private void insert(Long userId, String username, String action, String detail,
                        String ip, String traceId) {
        AuditLog log = new AuditLog();
        log.setUserId(userId);
        log.setUsername(truncate(username, 64));
        log.setAction(action);
        log.setDetail(detail == null ? null : detail.substring(0, Math.min(detail.length(), 480)));
        log.setIp(truncate(ip, 64));
        log.setTraceId(truncate(traceId, 64));
        log.setStoreId(UserContext.storeId());
        log.setRoleCode(truncate(String.join(",", UserContext.roles()), 64));
        log.setResult("SUCCESS");
        auditLogMapper.insert(log);
    }

    public List<AuditLog> list(String action, Integer limit) {
        return auditLogMapper.selectList(Wrappers.<AuditLog>lambdaQuery()
                .eq(action != null && !action.isBlank(), AuditLog::getAction, action)
                .orderByDesc(AuditLog::getId)
                .last("limit " + (limit == null || limit <= 0 ? 100 : Math.min(limit, 500))));
    }

    /** 导出用：最多 5000 行，按动作过滤。 */
    public List<AuditLog> exportRows(String action) {
        return auditLogMapper.selectList(Wrappers.<AuditLog>lambdaQuery()
                .eq(action != null && !action.isBlank(), AuditLog::getAction, action)
                .orderByDesc(AuditLog::getId)
                .last("limit 5000"));
    }

    /** 审计日志分页：日志量随时间无限增长，前端按页拉取。 */
    public PageResult<AuditLog> page(String action, Integer page, Integer size) {
        Page<AuditLog> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<AuditLog> result = auditLogMapper.selectPage(p,
                Wrappers.<AuditLog>lambdaQuery()
                        .eq(action != null && !action.isBlank(), AuditLog::getAction, action)
                        .orderByDesc(AuditLog::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    private String currentIp() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }
        HttpServletRequest request = attributes.getRequest();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        return realIp == null || realIp.isBlank() ? request.getRemoteAddr() : realIp.trim();
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
