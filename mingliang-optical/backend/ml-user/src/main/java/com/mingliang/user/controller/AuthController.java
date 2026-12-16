package com.mingliang.user.controller;

import com.mingliang.common.result.R;
import com.mingliang.common.security.AuthSession;
import com.mingliang.user.dto.LoginDTO;
import com.mingliang.user.dto.PasswordChangeDTO;
import com.mingliang.user.dto.RefreshTokenDTO;
import com.mingliang.user.dto.RegisterDTO;
import com.mingliang.user.service.AuthService;
import com.mingliang.user.vo.LoginVO;
import com.mingliang.user.vo.RefreshTokenVO;
import com.mingliang.user.vo.SessionVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /** 登录。网关白名单放行。 */
    @PostMapping("/login")
    public R<LoginVO> login(@Valid @RequestBody LoginDTO dto) {
        return R.ok(authService.login(dto));
    }

    /** 顾客自助注册。网关白名单放行，注册成功直接返回登录态。 */
    @PostMapping("/register")
    public R<LoginVO> register(@Valid @RequestBody RegisterDTO dto) {
        return R.ok(authService.register(dto));
    }

    /** 当前登录用户 + 菜单。 */
    @GetMapping("/me")
    public R<LoginVO> me() {
        return R.ok(authService.currentUser());
    }

    /**
     * 刷新访问令牌。网关白名单放行：access token 已过期时也必须能调。
     * 只返回新令牌，不回菜单等大对象。
     */
    @PostMapping("/token/refresh")
    public R<RefreshTokenVO> refresh(@Valid @RequestBody RefreshTokenDTO dto) {
        return R.ok(authService.refresh(dto.refreshToken()));
    }

    /** 退出登录：服务端撤销当前设备会话。 */
    @PostMapping("/logout")
    public R<Void> logout() {
        authService.logout();
        return R.ok();
    }

    /** 修改自己的密码。 */
    @PostMapping("/password")
    public R<Void> changePassword(@Valid @RequestBody PasswordChangeDTO dto) {
        authService.changePassword(dto);
        return R.ok();
    }

    /** 当前账号的登录设备列表。 */
    @GetMapping("/sessions")
    public R<List<SessionVO>> sessions() {
        return R.ok(authService.sessions());
    }

    /** 撤销指定设备会话；只能撤销自己账号的会话。 */
    @DeleteMapping("/sessions/{id}")
    public R<Void> revokeSession(@PathVariable Long id) {
        authService.revokeSession(id);
        return R.ok();
    }

    /** 退出其他设备，保留当前设备。 */
    @PostMapping("/sessions/revoke-others")
    public R<Void> revokeOtherSessions() {
        authService.revokeOtherSessions();
        return R.ok();
    }

    /** 网关内部调用：读取账号状态与最新角色，不对外暴露业务数据。 */
    @GetMapping("/auth/context/{userId}")
    public R<AuthSession> authContext(@PathVariable Long userId,
                                     @RequestParam(value = "sid", required = false) String sid) {
        return R.ok(authService.authContext(userId, sid));
    }
}
