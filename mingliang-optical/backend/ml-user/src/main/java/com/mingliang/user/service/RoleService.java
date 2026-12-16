package com.mingliang.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.user.entity.SysMenu;
import com.mingliang.user.entity.SysRole;
import com.mingliang.user.mapper.SysMenuMapper;
import com.mingliang.user.mapper.SysRoleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.mingliang.common.security.RoleCode.SYS_ADMIN;

/**
 * 角色与菜单授权管理（平台视角）。
 *
 * 护栏：
 * - SYS_ADMIN 角色行只读：避免把平台治理菜单配坏后自己把自己锁在门外；
 * - 菜单授权更新写审计，撤掉菜单后管理端导航/路由守卫下一次请求即失效。
 */
@Service
@RequiredArgsConstructor
public class RoleService {

    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final AuditService auditService;

    public List<SysRole> list() {
        return roleMapper.selectList(Wrappers.<SysRole>lambdaQuery().orderByAsc(SysRole::getId));
    }

    public List<SysMenu> allMenus() {
        return menuMapper.selectList(Wrappers.<SysMenu>lambdaQuery()
                .orderByAsc(SysMenu::getSort)
                .orderByAsc(SysMenu::getId));
    }

    public List<Long> roleMenuIds(Long roleId) {
        requireRole(roleId);
        return roleMapper.selectMenuIds(roleId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateMenus(Long roleId, List<Long> menuIds) {
        SysRole role = requireRole(roleId);
        if (SYS_ADMIN.equals(role.getCode())) {
            throw new BizException(403, "系统管理员角色不可编辑，避免平台治理权限被误配");
        }
        List<Long> normalized = menuIds == null
                ? List.of()
                : menuIds.stream().distinct().toList();
        if (!normalized.isEmpty()) {
            Long count = menuMapper.selectCount(Wrappers.<SysMenu>lambdaQuery()
                    .in(SysMenu::getId, normalized));
            if (count == null || count != normalized.size()) {
                throw new BizException("菜单列表包含不存在的菜单，请刷新后重试");
            }
        }
        roleMapper.deleteMenus(roleId);
        for (Long menuId : normalized) {
            roleMapper.insertMenu(roleId, menuId);
        }
        auditService.record(UserContext.userId(), actorName(), "ROLE_MENU_UPDATE",
                "角色 " + role.getCode() + " 菜单授权更新为 " + normalized.size() + " 项");
    }

    private SysRole requireRole(Long roleId) {
        SysRole role = roleMapper.selectById(roleId);
        if (role == null) {
            throw new BizException("角色不存在");
        }
        return role;
    }

    private String actorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }
}
