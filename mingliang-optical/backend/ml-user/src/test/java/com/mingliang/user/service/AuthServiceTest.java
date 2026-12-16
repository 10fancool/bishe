package com.mingliang.user.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.mingliang.common.exception.BizException;
import com.mingliang.user.dto.LoginDTO;
import com.mingliang.user.dto.RegisterDTO;
import com.mingliang.user.entity.Member;
import com.mingliang.user.entity.SysUser;
import com.mingliang.user.mapper.MemberMapper;
import com.mingliang.user.mapper.SysUserMapper;
import com.mingliang.user.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private SysUserMapper userMapper;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuditService auditService;

    @Mock
    private MemberMapper memberMapper;

    @Mock
    private SysUserRoleMapper userRoleMapper;

    @Mock
    private UserSessionService userSessionService;

    @Test
    void fifthWrongPasswordCreatesTemporaryThirtyMinuteStyleLock() {
        SysUser user = new SysUser();
        user.setId(9L);
        user.setUsername("tester");
        user.setStatus(1);
        user.setPassword("$2encoded");
        user.setFailedLoginCount(4);
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(user);
        when(passwordEncoder.matches("bad", "$2encoded")).thenReturn(false);

        AuthService service = new AuthService(userMapper, memberMapper, userRoleMapper,
                passwordEncoder, auditService, userSessionService);
        BizException error = assertThrows(BizException.class,
                () -> service.login(new LoginDTO("tester", "bad")));

        assertEquals(401, error.getCode());
        ArgumentCaptor<SysUser> captor = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).updateById(captor.capture());
        assertEquals(5, captor.getValue().getFailedLoginCount());
        assertNotNull(captor.getValue().getLoginLockedUntil());
    }

    /** 注册时手机号已被占用，必须拒绝而不是建出重复会员 */
    @Test
    void registerRejectsDuplicatedPhone() {
        Member existed = new Member();
        existed.setId(1L);
        existed.setPhone("13900001234");
        when(memberMapper.selectOne(any(Wrapper.class))).thenReturn(existed);

        AuthService service = new AuthService(userMapper, memberMapper, userRoleMapper,
                passwordEncoder, auditService, userSessionService);

        BizException error = assertThrows(BizException.class, () -> service.register(
                new RegisterDTO("13900001234", "abc123456", null)));
        assertEquals(409, error.getCode());
    }
}
