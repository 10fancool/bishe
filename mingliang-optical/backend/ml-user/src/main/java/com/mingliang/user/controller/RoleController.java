package com.mingliang.user.controller;

import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.user.dto.RoleMenuUpdateDTO;
import com.mingliang.user.entity.SysMenu;
import com.mingliang.user.entity.SysRole;
import com.mingliang.user.service.RoleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.mingliang.common.security.RoleCode.SYS_ADMIN;

/**
 * 角色与菜单授权管理（FR-OPS-07 落点）。
 * 仅平台视角的系统管理员可用；SYS_ADMIN 角色行本身只读。
 */
@RestController
@RequestMapping("/user/roles")
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;

    @GetMapping
    @RequireRole(SYS_ADMIN)
    public R<List<SysRole>> list() {
        return R.ok(roleService.list());
    }

    /** 全部菜单（平铺，含目录/菜单/按钮三类），供角色授权编辑树使用 */
    @GetMapping("/menus")
    @RequireRole(SYS_ADMIN)
    public R<List<SysMenu>> menus() {
        return R.ok(roleService.allMenus());
    }

    @GetMapping("/{roleId}/menus")
    @RequireRole(SYS_ADMIN)
    public R<List<Long>> roleMenus(@PathVariable Long roleId) {
        return R.ok(roleService.roleMenuIds(roleId));
    }

    @PutMapping("/{roleId}/menus")
    @RequireRole(SYS_ADMIN)
    public R<Void> updateMenus(@PathVariable Long roleId,
                               @Valid @RequestBody RoleMenuUpdateDTO dto) {
        roleService.updateMenus(roleId, dto.menuIds());
        return R.ok();
    }
}
