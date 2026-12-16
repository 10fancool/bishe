package com.mingliang.user.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.user.dto.EmployeeCreateDTO;
import com.mingliang.user.dto.PasswordResetDTO;
import com.mingliang.user.dto.RoleGrantDTO;
import com.mingliang.user.dto.ResourceGrantDTO;
import com.mingliang.user.service.UserAdminService;
import com.mingliang.user.entity.SysResourceGrant;
import com.mingliang.user.vo.UserAdminVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/user/admin")
@RequiredArgsConstructor
public class UserAdminController {

    private final UserAdminService userAdminService;

    @GetMapping("/users")
    @RequireRole({SYS_ADMIN, HQ_OPS, STORE_MGR})
    public R<?> users(@RequestParam(required = false) Integer page,
                      @RequestParam(required = false) Integer size) {
        if (page != null) {
            var result = userAdminService.pageUsers(page, size);
            return R.ok(PageResult.of(result.getTotal(), result.getList().stream()
                    .map(UserAdminVO::withMaskedPhone)
                    .toList()));
        }
        return R.ok(userAdminService.listUsers().stream()
                .map(UserAdminVO::withMaskedPhone)
                .toList());
    }

    @PostMapping("/users")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Void> create(@Valid @RequestBody EmployeeCreateDTO dto) {
        userAdminService.createEmployee(dto);
        return R.ok();
    }

    @PostMapping("/users/{id}/store")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Void> transferStore(@PathVariable Long id, @RequestParam Long storeId) {
        userAdminService.transferStore(id, storeId);
        return R.ok();
    }

    @PostMapping("/users/{id}/roles/permanent")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Void> grantPermanentRole(@PathVariable Long id, @RequestParam String roleCode) {
        userAdminService.grantPermanentRole(id, roleCode);
        return R.ok();
    }

    @DeleteMapping("/users/{id}/roles/permanent")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Void> revokePermanentRole(@PathVariable Long id, @RequestParam String roleCode) {
        userAdminService.revokePermanentRole(id, roleCode);
        return R.ok();
    }

    @PostMapping("/users/{id}/status")
    @RequireRole({SYS_ADMIN})
    public R<Void> status(@PathVariable Long id, @RequestParam boolean enabled) {
        userAdminService.setStatus(id, enabled);
        return R.ok();
    }

    @PostMapping("/users/{id}/force-logout")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Void> forceLogout(@PathVariable Long id) {
        userAdminService.forceLogout(id);
        return R.ok();
    }

    @PostMapping("/users/{id}/password")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Void> resetPassword(@PathVariable Long id,
                                 @Valid @RequestBody PasswordResetDTO dto) {
        userAdminService.resetPassword(id, dto.newPassword());
        return R.ok();
    }

    @PostMapping("/users/{id}/roles/grant")
    @RequireRole({SYS_ADMIN, HQ_OPS, STORE_MGR})
    public R<Void> grant(@PathVariable Long id, @Valid @RequestBody RoleGrantDTO dto) {
        userAdminService.grantTemporaryRole(id, dto);
        return R.ok();
    }

    @PostMapping("/users/{id}/roles/revoke")
    @RequireRole({SYS_ADMIN, HQ_OPS, STORE_MGR})
    public R<Void> revoke(@PathVariable Long id, @RequestParam String roleCode) {
        userAdminService.revokeTemporaryRole(id, roleCode);
        return R.ok();
    }

    @PostMapping("/users/{id}/resource-grants")
    @RequireRole({SYS_ADMIN, HQ_OPS, STORE_MGR})
    public R<SysResourceGrant> grantResource(@PathVariable Long id,
                                             @Valid @RequestBody ResourceGrantDTO dto) {
        return R.ok(userAdminService.grantResource(id, dto));
    }

    @PostMapping("/users/{id}/resource-grants/{grantId}/revoke")
    @RequireRole({SYS_ADMIN, HQ_OPS, STORE_MGR})
    public R<Void> revokeResource(@PathVariable Long id, @PathVariable Long grantId) {
        userAdminService.revokeResource(id, grantId);
        return R.ok();
    }
}
