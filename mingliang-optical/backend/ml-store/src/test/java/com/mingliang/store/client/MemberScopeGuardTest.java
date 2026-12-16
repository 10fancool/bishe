package com.mingliang.store.client;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.mingliang.common.security.RoleCode.OPTOMETRY;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MemberScopeGuardTest {

    @Mock
    private MemberClient memberClient;

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    private MemberScopeGuard guard() {
        return new MemberScopeGuard(memberClient);
    }

    private void loginOptometrist() {
        UserContext.set(new LoginUser(3L, "opto01", 1L, null,
                List.of(OPTOMETRY), List.of(), false));
    }

    private R<Map<String, Object>> member(Long storeId) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", 9L);
        data.put("storeId", storeId);
        return R.ok(data);
    }

    @Test
    void unboundMemberIsServiceable() {
        loginOptometrist();
        when(memberClient.detail(9L)).thenReturn(member(null));

        assertDoesNotThrow(() -> guard().checkServiceable(9L, 1L));
    }

    @Test
    void otherStoreMemberIsRejected() {
        loginOptometrist();
        when(memberClient.detail(9L)).thenReturn(member(3L));

        BizException error = assertThrows(BizException.class,
                () -> guard().checkServiceable(9L, 1L));
        assertEquals(403, error.getCode());
        assertEquals("该会员归属其他门店，无法在本店办理", error.getMessage());
    }

    @Test
    void missingMemberFailsClosed() {
        loginOptometrist();
        when(memberClient.detail(9L)).thenReturn(R.fail(500, "会员不存在"));

        BizException error = assertThrows(BizException.class,
                () -> guard().checkServiceable(9L, 1L));
        assertEquals(500, error.getCode());
        assertEquals("会员不存在", error.getMessage());
    }
}
