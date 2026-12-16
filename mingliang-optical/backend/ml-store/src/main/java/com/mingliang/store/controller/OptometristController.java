package com.mingliang.store.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.store.dto.OptometristDTO;
import com.mingliang.store.entity.Optometrist;
import com.mingliang.store.service.OptometristService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 验光师档案管理（含手机号、执业证书等 PII）。
 * 仅店长/总部运营/系统管理员可访问；读接口返回脱敏值。
 */
@RestController
@RequestMapping("/store/optometrist")
@RequiredArgsConstructor
public class OptometristController {

    private final OptometristService optometristService;

    @GetMapping("/list")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> list(@RequestParam(required = false) Long storeId,
                     @RequestParam(required = false) String keyword,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(optometristService.page(storeId, keyword, page, size));
        }
        return R.ok(optometristService.list(storeId, keyword));
    }

    @GetMapping("/{id}")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Optometrist> detail(@PathVariable Long id) {
        return R.ok(optometristService.detail(id));
    }

    @PostMapping
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Optometrist> create(@Valid @RequestBody OptometristDTO dto) {
        return R.ok(optometristService.create(dto));
    }

    @PutMapping("/{id}")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Optometrist> update(@PathVariable Long id, @Valid @RequestBody OptometristDTO dto) {
        return R.ok(optometristService.update(id, dto));
    }

    @PostMapping("/{id}/status")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> toggle(@PathVariable Long id, @RequestParam Integer value) {
        optometristService.toggleStatus(id, value);
        return R.ok();
    }

    /** 关联/解除关联员工登录账号；userId 为空表示解除关联。 */
    @PostMapping("/{id}/link-user")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Optometrist> linkUser(@PathVariable Long id,
                                   @RequestParam(required = false) Long userId) {
        return R.ok(optometristService.linkUser(id, userId));
    }
}
