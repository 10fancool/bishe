package com.mingliang.trade.client;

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

import static com.mingliang.common.security.RoleCode.CONSUMER;
import static com.mingliang.common.security.RoleCode.HQ_OPS;
import static com.mingliang.common.security.RoleCode.SALES;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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

    private void loginStaff(Long storeId) {
        UserContext.set(new LoginUser(7L, "sales01", storeId, null,
                List.of(SALES), List.of(), false));
    }

    private R<Map<String, Object>> member(Long storeId) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", 9L);
        data.put("storeId", storeId);
        return R.ok(data);
    }

    /** 未绑定门店的自助注册会员：允许首次到店服务 */
    @Test
    void unboundMemberIsServiceable() {
        loginStaff(1L);
        when(memberClient.detail(9L)).thenReturn(member(null));

        assertDoesNotThrow(() -> guard().checkServiceable(9L, 1L));
    }

    /** 本店会员：允许 */
    @Test
    void sameStoreMemberIsServiceable() {
        loginStaff(1L);
        when(memberClient.detail(9L)).thenReturn(member(1L));

        assertDoesNotThrow(() -> guard().checkServiceable(9L, 1L));
    }

    /** 外店会员：403，且提示是业务口径而不是服务异常 */
    @Test
    void otherStoreMemberIsRejected() {
        loginStaff(1L);
        when(memberClient.detail(9L)).thenReturn(member(2L));

        BizException error = assertThrows(BizException.class,
                () -> guard().checkServiceable(9L, 1L));
        assertEquals(403, error.getCode());
        assertEquals("该会员归属其他门店，无法在本店办理", error.getMessage());
    }

    /** 用户服务对跨店员工返回 403：翻译成同一句业务提示 */
    @Test
    void memberServiceForbiddenIsTranslated() {
        loginStaff(1L);
        when(memberClient.detail(9L)).thenReturn(R.fail(403, "无权操作其他门店的数据"));

        BizException error = assertThrows(BizException.class,
                () -> guard().checkServiceable(9L, 1L));
        assertEquals(403, error.getCode());
        assertEquals("该会员归属其他门店，无法在本店办理", error.getMessage());
    }

    /** 读不到会员归属时必须 fail-closed，不能把异常当成“未绑定”放行 */
    @Test
    void memberServiceFailureBlocksWrite() {
        loginStaff(1L);
        when(memberClient.detail(9L)).thenThrow(new RuntimeException("connect timed out"));

        BizException error = assertThrows(BizException.class,
                () -> guard().checkServiceable(9L, 1L));
        assertEquals(503, error.getCode());
    }

    /** 顾客本人：不需要查会员归属 */
    @Test
    void consumerIsNotChecked() {
        UserContext.set(new LoginUser(11L, "13900001234", null, 9L,
                List.of(CONSUMER), List.of(), false));

        assertDoesNotThrow(() -> guard().checkServiceable(9L, 1L));
        verify(memberClient, never()).detail(anyLong());
    }

    /** 总部/管理员：不受门店限制，也不查归属 */
    @Test
    void privilegedUserIsNotChecked() {
        UserContext.set(new LoginUser(1L, "admin", null, null,
                List.of(HQ_OPS), List.of(), false));

        assertDoesNotThrow(() -> guard().checkServiceable(9L, 1L));
        verify(memberClient, never()).detail(anyLong());
    }
}
