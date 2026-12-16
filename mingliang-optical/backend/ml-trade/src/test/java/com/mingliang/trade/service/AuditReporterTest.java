package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.common.web.TraceIdFilter;
import com.mingliang.trade.client.AuditClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 审计上报必须带真实操作人、IP 与 traceId，而不是固定的 system。
 */
@ExtendWith(MockitoExtension.class)
class AuditReporterTest {

    @Mock
    private AuditClient auditClient;

    @AfterEach
    void clearContext() {
        UserContext.clear();
        RequestContextHolder.resetRequestAttributes();
        MDC.clear();
    }

    @Test
    void reportsRealActorIpAndTraceId() {
        UserContext.set(new LoginUser(7L, "mgr01", 1L, null,
                List.of(STORE_MGR), List.of(), false));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.8");
        request.addHeader("X-Forwarded-For", "203.0.113.9, 10.0.0.8");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        MDC.put(TraceIdFilter.TRACE_ID, "trace-abc123");

        new AuditReporter(auditClient).report("PICKUP", "订单已核销");

        Map<String, Object> body = capturedBody();
        assertEquals(7L, body.get("userId"));
        assertEquals("mgr01", body.get("username"));
        assertEquals("203.0.113.9", body.get("ip"));
        assertEquals("trace-abc123", body.get("traceId"));
    }

    @Test
    void fallsBackToSystemWithoutUserOrRequestContext() {
        new AuditReporter(auditClient).report("SYSTEM_JOB", "定时任务");

        Map<String, Object> body = capturedBody();
        assertNull(body.get("userId"));
        assertEquals("system", body.get("username"));
        assertEquals("", body.get("ip"));
        assertNull(body.get("traceId"));
    }

    /** 普通上报：审计服务返回失败只告警，不阻断业务 */
    @Test
    void bestEffortReportDoesNotThrowWhenAuditFails() {
        when(auditClient.record(any())).thenReturn(R.fail(503, "audit down"));

        new AuditReporter(auditClient).report("ORDER_CREATE", "下单");
    }

    /** 关键上报：审计服务返回失败必须抛 503，让业务事务回滚 */
    @Test
    void requiredReportThrowsWhenAuditRejects() {
        when(auditClient.record(any())).thenReturn(R.fail(503, "审计写入失败"));

        BizException error = assertThrows(BizException.class,
                () -> new AuditReporter(auditClient).reportRequired("PICKUP", "订单已核销"));

        assertEquals(503, error.getCode());
        assertEquals("审计写入失败，操作已取消，请稍后重试", error.getMessage());
    }

    /** 关键上报：调用异常同样阻断 */
    @Test
    void requiredReportThrowsWhenAuditUnavailable() {
        when(auditClient.record(any())).thenThrow(new RuntimeException("connect timed out"));

        BizException error = assertThrows(BizException.class,
                () -> new AuditReporter(auditClient).reportRequired("REFUND_APPROVE", "退款通过"));

        assertEquals(503, error.getCode());
    }

    /** 关键上报会明确标记 required，用户服务据此选择强制写入 */
    @Test
    void requiredReportMarksBodyAsRequired() {
        when(auditClient.record(any())).thenReturn(R.ok());

        new AuditReporter(auditClient).reportRequired("ORDER_AUDIT", "审核通过");

        Map<String, Object> body = capturedBody();
        assertEquals(true, body.get("required"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturedBody() {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(auditClient).record(captor.capture());
        return captor.getValue();
    }
}
