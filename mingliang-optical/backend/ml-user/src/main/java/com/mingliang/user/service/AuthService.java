package com.mingliang.user.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.security.AuthSession;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.JwtUtils;
import com.mingliang.user.dto.LoginDTO;
import com.mingliang.user.dto.PasswordChangeDTO;
import com.mingliang.user.dto.RegisterDTO;
import com.mingliang.user.entity.Member;
import com.mingliang.user.entity.SysMenu;
import com.mingliang.user.entity.SysUser;
import com.mingliang.user.mapper.MemberMapper;
import com.mingliang.user.mapper.SysUserMapper;
import com.mingliang.user.mapper.SysUserRoleMapper;
import com.mingliang.user.vo.LoginVO;
import com.mingliang.user.vo.MenuVO;
import com.mingliang.user.vo.RefreshTokenVO;
import com.mingliang.user.vo.SessionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final MemberMapper memberMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final UserSessionService sessionService;

    private static final int MAX_LOGIN_FAILURES = 5;
    private static final long LOGIN_LOCK_MINUTES = 15;

    @Value("${ml.jwt.secret}")
    private String secret;

    @Value("${ml.jwt.expire:86400}")
    private long expireSeconds;

    public LoginVO login(LoginDTO dto) {
        SysUser user = userMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, dto.username()));

        // 顾客用手机号登录：自助注册的账号名就是手机号，演示/历史账号的账号名是昵称，
        // 这里按 member.phone 反查其绑定账号，保证「手机号」与「账号名」两种输入都能登录。
        if (user == null && isPhone(dto.username())) {
            Member member = memberMapper.selectOne(
                    Wrappers.<Member>lambdaQuery().eq(Member::getPhone, dto.username()));
            if (member != null) {
                user = userMapper.selectOne(
                        Wrappers.<SysUser>lambdaQuery().eq(SysUser::getMemberId, member.getId()));
            }
        }

        if (user == null) {
            throw new BizException(401, "用户名或密码错误");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(403, "账号已停用，请联系管理员");
        }
        LocalDateTime now = LocalDateTime.now();
        if (user.getLoginLockedUntil() != null && user.getLoginLockedUntil().isAfter(now)) {
            long seconds = java.time.Duration.between(now, user.getLoginLockedUntil()).getSeconds();
            long minutes = Math.max(1, (seconds + 59) / 60);
            throw new BizException(429,
                    "登录失败次数过多，请 " + minutes + " 分钟后重试，或联系管理员协助");
        }
        if (!passwordMatches(dto.password(), user.getPassword())) {
            recordLoginFailure(user);
            throw new BizException(401, "用户名或密码错误");
        }

        resetLoginFailures(user.getId());

        if (userMapper.selectRoleCodes(user.getId()).isEmpty()) {
            throw new BizException(403, "账号未分配有效岗位，请联系管理员");
        }

        // 演示数据用明文密码，首次登录成功后自动升级为 BCrypt
        if (user.getPassword() != null && !user.getPassword().startsWith("$2")) {
            SysUser upgrade = new SysUser();
            upgrade.setId(user.getId());
            upgrade.setPassword(passwordEncoder.encode(dto.password()));
            userMapper.updateById(upgrade);
        }

        auditService.record(user.getId(), user.getUsername(), "LOGIN",
                "登录成功，角色 " + userMapper.selectRoleCodes(user.getId()));

        // 每次登录一条设备会话；access token 的 sid 指向它，
        // 撤销会话后下一次请求就会被网关拦下，不需要等 token 自然过期。
        UserSessionService.SessionTokens session = sessionService.create(user);
        return buildLoginVO(user, session.sessionKey(), session.refreshToken());
    }

    /**
     * 当前登录用户。
     * 不新建会话：沿用请求上下文里的 sid 续签，refresh token 返回 null，
     * 前端保存时必须保留原有的 refresh token，否则静默刷新就断了。
     */
    public LoginVO currentUser() {
        Long userId = UserContext.userId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        return buildLoginVO(user, UserContext.sessionId(), null);
    }

    /** 退出登录：只撤销当前设备会话，其他设备保持在线。 */
    public void logout() {
        Long userId = UserContext.userId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        String sessionKey = UserContext.sessionId();
        if (sessionKey == null || sessionKey.isBlank()) {
            // 没有 sid 说明令牌不完整，宁可全撤也不能留下可用的旧令牌
            sessionService.revokeAll(userId);
        } else {
            sessionService.revokeBySessionKey(userId, sessionKey);
        }
        auditService.record(userId, UserContext.username(), "LOGOUT", "退出登录并撤销当前设备会话");
    }

    /** 修改自己的密码：校验原密码，成功后撤销该账号全部会话。 */
    public void changePassword(PasswordChangeDTO dto) {
        Long userId = UserContext.userId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        if (!passwordMatches(dto.oldPassword(), user.getPassword())) {
            throw new BizException(401, "原密码不正确");
        }
        if (dto.oldPassword().equals(dto.newPassword())) {
            throw new BizException("新密码不能与原密码相同");
        }
        userMapper.updatePasswordAndRevokeSessions(userId, passwordEncoder.encode(dto.newPassword()));
        sessionService.revokeAll(userId);
        auditService.recordRequired(userId, user.getUsername(), "PASSWORD_CHANGE", "修改密码并撤销全部设备会话");
    }

    /**
     * 用 refresh token 换新 access token。
     * 刷新即轮换：旧 refresh token 立即失效，避免一个令牌被反复使用。
     */
    public RefreshTokenVO refresh(String refreshToken) {
        UserSessionService.RefreshResult result = sessionService.refresh(refreshToken);
        SysUser user = userMapper.selectById(result.userId());
        if (user == null) {
            throw new BizException(401, "用户不存在，请重新登录");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            sessionService.revokeAll(user.getId());
            throw new BizException(401, "账号已停用，请联系管理员");
        }
        List<String> roles = userMapper.selectRoleCodes(user.getId());
        if (roles.isEmpty()) {
            sessionService.revokeAll(user.getId());
            throw new BizException(403, "账号未分配有效岗位，请联系管理员");
        }
        int sessionVersion = user.getSessionVersion() == null ? 0 : user.getSessionVersion();
        String token = JwtUtils.create(user.getId(), user.getUsername(), user.getStoreId(),
                user.getMemberId(), roles, sessionVersion, result.sessionKey(),
                secret, expireSeconds);
        return new RefreshTokenVO(token, result.refreshToken(), sessionVersion);
    }

    /** 当前账号的有效设备会话列表。 */
    public List<SessionVO> sessions() {
        Long userId = UserContext.userId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        return sessionService.list(userId, UserContext.sessionId());
    }

    /** 撤销指定设备；只能撤销自己的会话，当前设备由前端禁用入口。 */
    public void revokeSession(Long sessionId) {
        Long userId = UserContext.userId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        if (sessionId == null) {
            throw new BizException("会话标识不能为空");
        }
        sessionService.revoke(userId, sessionId);
        auditService.record(userId, UserContext.username(), "SESSION_REVOKE",
                "撤销设备会话 #" + sessionId);
    }

    /** 退出其他设备，保留当前设备。 */
    public void revokeOtherSessions() {
        Long userId = UserContext.userId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        sessionService.revokeOthers(userId, UserContext.sessionId());
        auditService.record(userId, UserContext.username(), "SESSION_REVOKE_OTHERS",
                "退出其他设备，保留当前设备");
    }

    private LoginVO buildLoginVO(SysUser user, String sessionKey, String refreshToken) {
        List<String> roles = userMapper.selectRoleCodes(user.getId());
        List<MenuVO> menus = buildTree(userMapper.selectMenus(user.getId()));
        List<String> resourceGrants = userMapper.selectActiveResourceGrants(user.getId());
        int sessionVersion = user.getSessionVersion() == null ? 0 : user.getSessionVersion();
        String token = JwtUtils.create(user.getId(), user.getUsername(),
                user.getStoreId(), user.getMemberId(), roles, sessionVersion, sessionKey,
                secret, expireSeconds);

        return new LoginVO(token, user.getId(), user.getUsername(), user.getRealName(),
                user.getStoreId(), user.getMemberId(), roles, menus, sessionVersion,
                resourceGrants, refreshToken, sessionKey);
    }

    /**
     * 顾客自助注册：建会员档案 + 登录账号 + 授予 CONSUMER 角色，成功后直接登录。
     *
     * 手机号是会员的唯一业务键（member.phone 上有唯一索引），同时也是登录名，
     * 这样顾客不需要记另一个"用户名"。
     */
    @Transactional(rollbackFor = Exception.class)
    public LoginVO register(RegisterDTO dto) {
        String phone = dto.phone().trim();

        Member existing = memberMapper.selectOne(
                Wrappers.<Member>lambdaQuery().eq(Member::getPhone, phone));
        if (existing != null) {
            throw new BizException(409, "该手机号已注册，请直接登录");
        }
        SysUser existingUser = userMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, phone));
        if (existingUser != null) {
            throw new BizException(409, "该手机号已注册，请直接登录");
        }

        String name = dto.name() == null || dto.name().isBlank()
                ? "顾客" + phone.substring(phone.length() - 4)
                : dto.name().trim();

        Member member = new Member();
        member.setPhone(phone);
        member.setName(name);
        member.setLevel("普通");
        member.setPoints(0);
        member.setCreateTime(LocalDateTime.now());
        memberMapper.insert(member);

        LocalDateTime now = LocalDateTime.now();
        SysUser user = new SysUser();
        user.setUsername(phone);
        user.setPassword(passwordEncoder.encode(dto.password()));
        user.setRealName(name);
        user.setPhone(phone);
        user.setMemberId(member.getId());
        user.setStatus(1);
        user.setSessionVersion(0);
        user.setFailedLoginCount(0);
        user.setCreateTime(now);
        user.setUpdateTime(now);
        userMapper.insert(user);

        Long roleId = userRoleMapper.selectRoleId(CONSUMER);
        if (roleId == null) {
            throw new BizException(500, "系统角色未初始化，请联系管理员");
        }
        userRoleMapper.insertGrant(user.getId(), roleId, "顾客自助注册", "system");

        auditService.record(user.getId(), user.getUsername(), "REGISTER", "顾客自助注册，手机号 " + phone);

        user.setMemberId(member.getId());
        // 注册即登录，同样建立一条设备会话，保证与登录后体验一致
        UserSessionService.SessionTokens session = sessionService.create(user);
        return buildLoginVO(user, session.sessionKey(), session.refreshToken());
    }

    /**
     * 仅供网关在每次请求时读取实时权限。角色撤销、调店或账号停用
     * 会在下一次请求生效，不依赖 JWT 中签发时的历史快照。
     *
     * sid 用来校验会话本身：会话被撤销、过期或伪造时统一 401，
     * 这样“退出登录/踢下线”才能立刻生效。
     */
    public AuthSession authContext(Long userId, String sid) {
        CurrentUserGuard.requireInternal();
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        if (sid == null || sid.isBlank() || !sessionService.validate(userId, sid)) {
            throw new BizException(401, "登录已失效，请重新登录");
        }
        boolean enabled = user.getStatus() != null && user.getStatus() == 1;
        int sessionVersion = user.getSessionVersion() == null ? 0 : user.getSessionVersion();
        return new AuthSession(
                user.getId(),
                user.getUsername(),
                user.getStoreId(),
                user.getMemberId(),
                enabled ? userMapper.selectRoleCodes(user.getId()) : List.of(),
                sessionVersion,
                enabled,
                enabled ? userMapper.selectActiveResourceGrants(user.getId()) : List.of()
        );
    }

    private boolean passwordMatches(String raw, String stored) {
        if (stored == null) {
            return false;
        }
        if (stored.startsWith("$2")) {
            return passwordEncoder.matches(raw, stored);
        }
        return stored.equals(raw);
    }

    private void recordLoginFailure(SysUser user) {
        int failed = user.getFailedLoginCount() == null ? 0 : user.getFailedLoginCount();
        failed++;
        SysUser update = new SysUser();
        update.setId(user.getId());
        update.setFailedLoginCount(failed);
        if (failed >= MAX_LOGIN_FAILURES) {
            update.setLoginLockedUntil(LocalDateTime.now().plusMinutes(LOGIN_LOCK_MINUTES));
            auditService.record(user.getId(), user.getUsername(), "LOGIN_RATE_LIMIT",
                    "连续登录失败 " + failed + " 次，账号临时锁定 "
                            + LOGIN_LOCK_MINUTES + " 分钟");
        }
        userMapper.updateById(update);
    }

    private void resetLoginFailures(Long userId) {
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, userId)
                .set(SysUser::getFailedLoginCount, 0)
                .set(SysUser::getLoginLockedUntil, null));
    }

    private List<MenuVO> buildTree(List<SysMenu> menus) {
        Map<Long, MenuVO> map = new LinkedHashMap<>();
        for (SysMenu m : menus) {
            map.put(m.getId(), toVO(m));
        }

        List<MenuVO> roots = new ArrayList<>();
        for (MenuVO vo : map.values()) {
            MenuVO parent = vo.getParentId() == null ? null : map.get(vo.getParentId());
            if (parent == null) {
                roots.add(vo);
            } else {
                parent.getChildren().add(vo);
            }
        }
        return roots;
    }

    private MenuVO toVO(SysMenu m) {
        MenuVO vo = new MenuVO();
        vo.setId(m.getId());
        vo.setParentId(m.getParentId());
        vo.setName(m.getName());
        vo.setPath(m.getPath());
        vo.setPerm(m.getPerm());
        vo.setIcon(m.getIcon());
        vo.setType(m.getType());
        vo.setSort(m.getSort());
        return vo;
    }

    /** 是否形如 11 位手机号；只有手机号才走 member 反查，避免员工账号名误命中 */
    private boolean isPhone(String value) {
        return value != null && value.matches("^1[3-9]\\d{9}$");
    }
}
