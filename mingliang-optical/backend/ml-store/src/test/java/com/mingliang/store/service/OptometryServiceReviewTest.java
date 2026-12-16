package com.mingliang.store.service;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.store.client.MemberScopeGuard;
import com.mingliang.store.client.NotifyClient;
import com.mingliang.store.entity.OptometryRecord;
import com.mingliang.store.mapper.OptometryRecordMapper;
import com.mingliang.store.mapper.RxShareGrantMapper;
import com.mingliang.store.mapper.SensitiveAccessLogMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OptometryServiceReviewTest {

    @Mock
    private OptometryRecordMapper recordMapper;

    @Mock
    private PrescriptionQcService qcService;

    @Mock
    private SensitiveAccessLogMapper accessLogMapper;

    @Mock
    private FieldPolicyService fieldPolicyService;

    @Mock
    private RxShareGrantMapper shareGrantMapper;

    @Mock
    private AuditReporter auditReporter;

    @Mock
    private NotifyClient notifyClient;

    @Mock
    private MemberScopeGuard memberScopeGuard;

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void storeManagerCannotReviewOwnPrescription() {
        UserContext.set(new LoginUser(
                3L, "opto01", 1L, null,
                List.of(STORE_MGR, OPTOMETRY), List.of(), false));

        OptometryRecord record = new OptometryRecord();
        record.setId(9L);
        record.setStoreId(1L);
        record.setOwnerUserId(3L);
        record.setReviewStatus("PENDING");
        when(recordMapper.selectById(9L)).thenReturn(record);

        BizException error = assertThrows(BizException.class,
                () -> new OptometryService(recordMapper, qcService, accessLogMapper, fieldPolicyService, shareGrantMapper, auditReporter, notifyClient, memberScopeGuard)
                        .review(9L, true, "通过"));

        assertEquals(403, error.getCode());
        assertEquals("复核人不得与原验光师为同一账号", error.getMessage());
    }

    @Test
    void systemAdministratorCannotMakeClinicalReviewDecision() {
        UserContext.set(new LoginUser(
                1L, "admin", null, null,
                List.of(SYS_ADMIN, HQ_OPS), List.of(), false));

        OptometryRecord record = new OptometryRecord();
        record.setId(10L);
        record.setStoreId(1L);
        record.setOwnerUserId(3L);
        record.setReviewStatus("PENDING");
        when(recordMapper.selectById(10L)).thenReturn(record);

        BizException error = assertThrows(BizException.class,
                () -> new OptometryService(recordMapper, qcService, accessLogMapper, fieldPolicyService, shareGrantMapper, auditReporter, notifyClient, memberScopeGuard)
                        .review(10L, true, "通过"));

        assertEquals(403, error.getCode());
        assertEquals("只有店长或获指定单据授权的员工可以复核", error.getMessage());
    }
}
