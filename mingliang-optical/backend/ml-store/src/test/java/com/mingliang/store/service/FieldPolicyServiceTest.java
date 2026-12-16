package com.mingliang.store.service;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.store.dto.FieldPolicyUpdateDTO;
import com.mingliang.store.entity.FieldAccessPolicy;
import com.mingliang.store.entity.FieldPolicyChange;
import com.mingliang.store.mapper.FieldAccessPolicyMapper;
import com.mingliang.store.mapper.FieldPolicyChangeMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 字段披露策略：
 * 1) 调用者不能修改自己所在岗位的策略（防自我提权，旁路敏感访问审批流）；
 * 2) 修改他人岗位的策略写审计与变更历史。
 */
@ExtendWith(MockitoExtension.class)
class FieldPolicyServiceTest {

    @Mock
    private FieldAccessPolicyMapper policyMapper;

    @Mock
    private FieldPolicyChangeMapper changeMapper;

    @Mock
    private AuditReporter auditReporter;

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void adminCannotEscalatePolicyOfOwnRole() {
        UserContext.set(new LoginUser(1L, "admin", null, null,
                List.of(SYS_ADMIN), List.of(), false));
        FieldPolicyUpdateDTO dto = new FieldPolicyUpdateDTO(SYS_ADMIN, "FULL", "想直接看全部数据");

        BizException error = assertThrows(BizException.class, () -> service().update(dto));

        assertEquals(403, error.getCode());
        verify(policyMapper, never()).insert(any(FieldAccessPolicy.class));
        verify(policyMapper, never()).updateById(any(FieldAccessPolicy.class));
        verify(changeMapper, never()).insert(any(FieldPolicyChange.class));
        verify(auditReporter, never()).report(any(), any());
    }

    @Test
    void adminCanConfigureOtherRoleAndWritesAudit() {
        UserContext.set(new LoginUser(1L, "admin", null, null,
                List.of(SYS_ADMIN), List.of(), false));
        FieldPolicyUpdateDTO dto = new FieldPolicyUpdateDTO(HQ_OPS, "HIDDEN", "收紧总部运营披露");
        FieldAccessPolicy existing = new FieldAccessPolicy();
        existing.setId(2L);
        existing.setAccessLevel("MASKED");
        existing.setVersion(1);
        when(policyMapper.selectOne(any())).thenReturn(existing);
        when(policyMapper.updateById(any(FieldAccessPolicy.class))).thenReturn(1);
        when(changeMapper.insert(any(FieldPolicyChange.class))).thenReturn(1);

        FieldAccessPolicy updated = service().update(dto);

        assertEquals("HIDDEN", updated.getAccessLevel());
        verify(auditReporter).report(eq("FIELD_POLICY_UPDATE"), any());
    }

    private FieldPolicyService service() {
        return new FieldPolicyService(policyMapper, changeMapper, auditReporter);
    }
}
