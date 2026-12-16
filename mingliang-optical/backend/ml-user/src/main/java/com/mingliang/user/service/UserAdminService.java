package com.mingliang.user.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.user.dto.EmployeeCreateDTO;
import com.mingliang.user.dto.RoleGrantDTO;
import com.mingliang.user.dto.ResourceGrantDTO;
import com.mingliang.user.entity.SysUser;
import com.mingliang.user.entity.SysResourceGrant;
import com.mingliang.user.mapper.SysResourceGrantMapper;
import com.mingliang.user.mapper.SysUserMapper;
import com.mingliang.user.mapper.SysUserRoleMapper;
import com.mingliang.user.vo.StaffUserVO;
import com.mingliang.user.vo.UserAdminVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class UserAdminService {

    private static final Set<String> TEMPORARY_ROLES =
            Set.of(SALES, OPTOMETRY, LAB, QC);

    /** 可通过账号管理分配的永久岗位；SYS_ADMIN 不开放分配，避免绕开平台治理。 */
    private static final Set<String> PERMANENT_ROLES = Set.of(
            SALES, OPTOMETRY, LAB, QC, STORE_MGR, ORDER_AUDIT, HQ_OPS);

    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysResourceGrantMapper resourceGrantMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final UserSessionService sessionService;

    /** 内部服务按 ID 查询员工账号，供门店服务校验验光师关联关系。 */
    public StaffUserVO staff(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException("账号不存在");
        }
        return new StaffUserVO(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getStoreId(),
                user.getMemberId(),
                user.getStatus(),
                userMapper.selectRoleCodes(userId));
    }

    public List<UserAdminVO> listUsers() {
        Long scopedStore = CurrentUserGuard.resolveStore(null);
        return userMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                        .isNull(SysUser::getMemberId)
                        .eq(scopedStore != null, SysUser::getStoreId, scopedStore)
                        .orderByAsc(SysUser::getId))
                .stream()
                .map(this::toVO)
                .toList();
    }

    /** 分页版账号列表：后台账号管理与员工授权页按页拉取，避免全量 + N+1。 */
    public PageResult<UserAdminVO> pageUsers(Integer page, Integer size) {
        Long scopedStore = CurrentUserGuard.resolveStore(null);
        Page<SysUser> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<SysUser> result = userMapper.selectPage(p,
                Wrappers.<SysUser>lambdaQuery()
                        .isNull(SysUser::getMemberId)
                        .eq(scopedStore != null, SysUser::getStoreId, scopedStore)
                        .orderByAsc(SysUser::getId));
        return PageResult.of(result.getTotal(), result.getRecords().stream()
                .map(this::toVO)
                .toList());
    }

    private UserAdminVO toVO(SysUser user) {
        return new UserAdminVO(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getPhone(),
                user.getStoreId(),
                user.getMemberId(),
                user.getStatus(),
                user.getSessionVersion() == null ? 0 : user.getSessionVersion(),
                userRoleMapper.selectAssignments(user.getId()),
                resourceGrantMapper.selectList(Wrappers.<SysResourceGrant>lambdaQuery()
                        .eq(SysResourceGrant::getUserId, user.getId())
                        .eq(SysResourceGrant::getStatus, 1)
                        .gt(SysResourceGrant::getExpireAt, LocalDateTime.now())
                        .orderByDesc(SysResourceGrant::getId)));
    }

    @Transactional(rollbackFor = Exception.class)
    public void setStatus(Long userId, boolean enabled) {
        SysUser user = requireUser(userId);
        if (user.getId().equals(UserContext.userId()) && !enabled) {
            throw new BizException("不能停用当前登录账号");
        }
        userMapper.updateStatusAndRevokeSessions(userId, enabled ? 1 : 0);
        // 停用必须连会话行一起撤销：否则 refresh token 仍能换回新访问令牌，
        // 只靠 session_version 递增挡不住刷新接口。
        if (!enabled) {
            sessionService.revokeAll(userId);
        }
        audit(user, enabled ? "USER_ENABLE" : "USER_DISABLE",
                "账号 " + user.getUsername() + (enabled ? " 已启用" : " 已停用并撤销会话"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void createEmployee(EmployeeCreateDTO dto) {
        String username = dto.username().trim();
        SysUser existing = userMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        if (existing != null) {
            throw new BizException(409, "登录账号已存在：" + username);
        }
        List<String> roles = normalizeRoles(dto.roleCodes());

        String phone = dto.phone() == null || dto.phone().isBlank() ? null : dto.phone().trim();
        LocalDateTime now = LocalDateTime.now();
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(dto.password()));
        user.setRealName(dto.realName().trim());
        user.setPhone(phone);
        user.setStoreId(dto.storeId());
        user.setStatus(1);
        user.setSessionVersion(0);
        user.setFailedLoginCount(0);
        user.setCreateTime(now);
        user.setUpdateTime(now);
        userMapper.insert(user);

        String grantedBy = actorName();
        for (String roleCode : roles) {
            Long roleId = userRoleMapper.selectRoleId(roleCode);
            if (roleId == null) {
                throw new BizException("角色不存在: " + roleCode);
            }
            userRoleMapper.insertGrant(user.getId(), roleId, "新增员工初始岗位", grantedBy);
        }
        audit(user, "USER_CREATE",
                "新增员工账号，门店 " + dto.storeId() + "，岗位 " + roles);
    }

    @Transactional(rollbackFor = Exception.class)
    public void transferStore(Long userId, Long storeId) {
        SysUser target = requireEmployee(userId);
        if (target.getId().equals(UserContext.userId())) {
            throw new BizException("不能调整当前登录账号的门店");
        }
        Long previous = target.getStoreId();
        userMapper.updateStoreAndRevokeSessions(userId, storeId);
        sessionService.revokeAll(userId);
        audit(target, "USER_TRANSFER_STORE",
                "门店归属 " + previous + " → " + storeId + "，旧会话已失效");
    }

    @Transactional(rollbackFor = Exception.class)
    public void grantPermanentRole(Long userId, String roleCode) {
        SysUser target = requireEmployee(userId);
        if (userId.equals(UserContext.userId())) {
            throw new BizException(403, "不能给自己授予岗位，请由其他管理员操作");
        }
        String normalized = normalizeRole(roleCode, PERMANENT_ROLES);
        if (userRoleMapper.countPermanentRole(userId, normalized) > 0) {
            throw new BizException("该账号已拥有永久岗位 " + normalized);
        }
        Long roleId = userRoleMapper.selectRoleId(normalized);
        if (roleId == null) {
            throw new BizException("角色不存在: " + normalized);
        }
        String grantedBy = actorName();
        // 临时岗位直接转永久；没有该岗位时新增一条永久授权
        if (userRoleMapper.promoteToPermanent(userId, roleId, "定岗为永久岗位", grantedBy) == 0) {
            userRoleMapper.insertGrant(userId, roleId, "定岗为永久岗位", grantedBy);
        }
        audit(target, "ROLE_GRANT_PERMANENT", "分配永久岗位 " + normalized);
    }

    @Transactional(rollbackFor = Exception.class)
    public void revokePermanentRole(Long userId, String roleCode) {
        SysUser target = requireEmployee(userId);
        String normalized = normalizeRole(roleCode, PERMANENT_ROLES);
        if (target.getId().equals(UserContext.userId())) {
            throw new BizException("不能撤销当前登录账号的永久岗位");
        }
        if (userRoleMapper.revokePermanentRole(userId, normalized) == 0) {
            throw new BizException("该账号没有此永久岗位");
        }
        audit(target, "ROLE_REVOKE_PERMANENT", "撤销永久岗位 " + normalized);
    }

    @Transactional(rollbackFor = Exception.class)
    public void forceLogout(Long userId) {
        SysUser user = requireUser(userId);
        userMapper.revokeSessions(userId);
        sessionService.revokeAll(userId);
        audit(user, "USER_REVOKE_SESSION", "强制下线账号 " + user.getUsername());
    }

    /** 管理员重置员工密码，并撤销该账号所有旧会话。 */
    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(Long userId, String newPassword) {
        SysUser user = requireEmployee(userId);
        userMapper.updatePasswordAndRevokeSessions(userId, passwordEncoder.encode(newPassword));
        sessionService.revokeAll(userId);
        audit(user, "USER_RESET_PASSWORD", "重置账号 " + user.getUsername() + " 的密码并撤销旧会话");
    }

    @Transactional(rollbackFor = Exception.class)
    public void grantTemporaryRole(Long userId, RoleGrantDTO dto) {
        SysUser target = requireUser(userId);
        if (userId.equals(UserContext.userId())) {
            throw new BizException(403, "不能给自己授予临时岗位，请由其他管理员操作");
        }
        String roleCode = dto.roleCode().trim().toUpperCase();
        checkGrantScope(target, roleCode);
        checkExpiry(dto.expireAt());

        Long roleId = userRoleMapper.selectRoleId(roleCode);
        if (roleId == null) {
            throw new BizException("角色不存在: " + roleCode);
        }

        String grantedBy = actorName();
        int updated = userRoleMapper.updateTemporaryGrant(
                userId, roleId, dto.expireAt(), dto.reason().trim(), grantedBy);
        if (updated == 0) {
            if (userRoleMapper.countRole(userId, roleCode) > 0) {
                throw new BizException("该账号已永久拥有此岗位，无需临时授权");
            }
            userRoleMapper.insertTemporaryGrant(
                    userId, roleId, dto.expireAt(), dto.reason().trim(), grantedBy);
        }
        audit(target, "ROLE_GRANT_TEMP",
                "临时授予 " + roleCode + "，到期 " + dto.expireAt() + "，依据：" + dto.reason());
    }

    @Transactional(rollbackFor = Exception.class)
    public void revokeTemporaryRole(Long userId, String roleCode) {
        SysUser target = requireUser(userId);
        String normalized = roleCode == null ? "" : roleCode.trim().toUpperCase();
        checkGrantScope(target, normalized);
        if (userRoleMapper.revokeTemporaryGrant(userId, normalized) == 0) {
            throw new BizException("该账号没有可撤销的临时岗位");
        }
        audit(target, "ROLE_REVOKE_TEMP", "撤销临时岗位 " + normalized);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysResourceGrant grantResource(Long userId, ResourceGrantDTO dto) {
        SysUser target = requireUser(userId);
        if (userId.equals(UserContext.userId())) {
            throw new BizException(403, "不能给自己授予单据权限，请由其他管理员操作");
        }
        if (target.getMemberId() != null) {
            throw new BizException("顾客账号不能获得员工单据权限");
        }
        String permission = dto.permission().trim().toUpperCase();
        String resourceType = dto.resourceType().trim().toUpperCase();
        if (!"RX_REVIEW".equals(permission) || !RESOURCE_OPTOMETRY.equals(resourceType)) {
            throw new BizException("当前仅支持指定验光单的复核授权");
        }
        Long storeId = dto.storeId() == null ? target.getStoreId() : dto.storeId();
        if (storeId == null) {
            throw new BizException("单据授权必须指定门店");
        }
        if (!CurrentUserGuard.isPrivileged()
                && (UserContext.storeId() == null || !UserContext.storeId().equals(storeId))) {
            throw new BizException(403, "店长只能授予本门店单据权限");
        }
        checkExpiry(dto.expireAt());

        SysResourceGrant grant = new SysResourceGrant();
        grant.setUserId(userId);
        grant.setPermission(permission);
        grant.setResourceType(resourceType);
        grant.setResourceId(dto.resourceId());
        grant.setStoreId(storeId);
        grant.setValidFrom(LocalDateTime.now());
        grant.setExpireAt(dto.expireAt());
        grant.setReason(dto.reason().trim());
        grant.setGrantedBy(actorName());
        grant.setStatus(1);
        resourceGrantMapper.insert(grant);

        audit(target, "RESOURCE_GRANT",
                "授予 " + resourceType + "#" + dto.resourceId() + " 的 " + permission
                        + " 权限，到期 " + dto.expireAt() + "，依据：" + dto.reason());
        return grant;
    }

    @Transactional(rollbackFor = Exception.class)
    public void revokeResource(Long userId, Long grantId) {
        SysUser target = requireUser(userId);
        SysResourceGrant grant = resourceGrantMapper.selectById(grantId);
        if (grant == null || !userId.equals(grant.getUserId())) {
            throw new BizException("单据授权不存在");
        }
        if (!CurrentUserGuard.isPrivileged()
                && (UserContext.storeId() == null || !UserContext.storeId().equals(grant.getStoreId()))) {
            throw new BizException(403, "无权撤销其他门店的单据授权");
        }
        grant.setStatus(0);
        resourceGrantMapper.updateById(grant);
        audit(target, "RESOURCE_REVOKE",
                "撤销 " + grant.getResourceType() + "#" + grant.getResourceId()
                        + " 的 " + grant.getPermission() + " 权限");
    }

    private List<String> normalizeRoles(List<String> raw) {
        LinkedHashSet<String> roles = new LinkedHashSet<>();
        for (String code : raw) {
            if (code == null || code.isBlank()) {
                continue;
            }
            roles.add(normalizeRole(code, PERMANENT_ROLES));
        }
        if (roles.isEmpty()) {
            throw new BizException("至少分配一个员工岗位");
        }
        return List.copyOf(roles);
    }

    private String normalizeRole(String raw, Set<String> allowed) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new BizException("不支持的员工岗位: " + normalized);
        }
        if (HQ_OPS.equals(normalized) && !UserContext.hasRole(SYS_ADMIN)) {
            throw new BizException(403, "只有系统管理员可以分配总部运营岗位");
        }
        return normalized;
    }

    private SysUser requireEmployee(Long userId) {
        SysUser user = requireUser(userId);
        if (user.getMemberId() != null) {
            throw new BizException("顾客账号不能作为员工管理");
        }
        if (!UserContext.hasRole(SYS_ADMIN)
                && userMapper.selectRoleCodes(userId).contains(SYS_ADMIN)) {
            throw new BizException(403, "无权管理系统管理员账号");
        }
        return user;
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException("账号不存在");
        }
        if (!CurrentUserGuard.isPrivileged()
                && (UserContext.storeId() == null || !UserContext.storeId().equals(user.getStoreId()))) {
            throw new BizException(403, "只能管理本门店账号");
        }
        return user;
    }

    private void checkGrantScope(SysUser target, String roleCode) {
        if (!TEMPORARY_ROLES.contains(roleCode)) {
            throw new BizException("临时授权仅支持店员、验光师、加工师和质检员");
        }
        if (target.getMemberId() != null) {
            throw new BizException("顾客账号不能授予员工岗位");
        }
        if (CurrentUserGuard.isPrivileged()) {
            return;
        }
        if (UserContext.storeId() == null || !UserContext.storeId().equals(target.getStoreId())) {
            throw new BizException(403, "店长只能为本门店员工授权");
        }
    }

    private void checkExpiry(LocalDateTime expireAt) {
        LocalDateTime now = LocalDateTime.now();
        if (!expireAt.isAfter(now)) {
            throw new BizException("授权到期时间必须晚于当前时间");
        }
        if (expireAt.isAfter(now.plusDays(7))) {
            throw new BizException("临时授权最长 7 天，请重新评估权限需求");
        }
    }

    private void audit(SysUser target, String action, String detail) {
        auditService.recordRequired(UserContext.userId(), actorName(), action,
                "目标账号 " + target.getUsername() + "：" + detail);
    }

    private String actorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }
}
