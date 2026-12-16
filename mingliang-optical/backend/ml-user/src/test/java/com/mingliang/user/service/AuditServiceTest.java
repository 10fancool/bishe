package com.mingliang.user.service;

import com.mingliang.common.exception.BizException;
import com.mingliang.user.entity.AuditLog;
import com.mingliang.user.mapper.AuditLogMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 审计写入的失败语义：
 * 普通操作 best-effort（只告警），关键操作必须阻断业务。
 */
@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    @Mock
    private AuditLogMapper auditLogMapper;

    private AuditService service(boolean strict) {
        AuditService auditService = new AuditService(auditLogMapper);
        ReflectionTestUtils.setField(auditService, "strict", strict);
        return auditService;
    }

    /** 普通操作：审计库异常不能让登录等主流程失败 */
    @Test
    void bestEffortRecordSwallowsFailure() {
        when(auditLogMapper.insert(any(AuditLog.class))).thenThrow(new RuntimeException("db down"));

        assertDoesNotThrow(() -> service(false).record(1L, "admin", "LOGIN", "登录成功"));
    }

    /** 严格模式：普通操作失败也要阻断 */
    @Test
    void strictModeBlocksBestEffortRecord() {
        when(auditLogMapper.insert(any(AuditLog.class))).thenThrow(new RuntimeException("db down"));

        BizException error = assertThrows(BizException.class,
                () -> service(true).record(1L, "admin", "LOGIN", "登录成功"));
        assertEquals(503, error.getCode());
        assertEquals("审计写入失败，操作已取消，请稍后重试", error.getMessage());
    }

    /** 关键操作：写不进去必须抛错，让业务事务回滚 */
    @Test
    void requiredRecordThrowsOnFailure() {
        when(auditLogMapper.insert(any(AuditLog.class))).thenThrow(new RuntimeException("db down"));

        BizException error = assertThrows(BizException.class,
                () -> service(false).recordRequired(1L, "admin", "USER_DISABLE", "停用账号"));
        assertEquals(503, error.getCode());
    }

    /** 关键操作成功时正常落库，不误报 */
    @Test
    void requiredRecordWritesWhenHealthy() {
        when(auditLogMapper.insert(any(AuditLog.class))).thenReturn(1);

        assertDoesNotThrow(() -> service(false).recordRequired(1L, "admin", "PICKUP", "取镜核销"));
        verify(auditLogMapper).insert(any(AuditLog.class));
    }
}
