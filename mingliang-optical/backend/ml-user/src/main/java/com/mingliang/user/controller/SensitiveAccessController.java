package com.mingliang.user.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.user.dto.SensitiveAccessRequestDTO;
import com.mingliang.user.entity.SensitiveAccessRequest;
import com.mingliang.user.service.SensitiveAccessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/user/access-requests")
@RequiredArgsConstructor
public class SensitiveAccessController {

    private final SensitiveAccessService sensitiveAccessService;

    @PostMapping
    @RequireRole({SYS_ADMIN})
    public R<SensitiveAccessRequest> create(
            @Valid @RequestBody SensitiveAccessRequestDTO dto) {
        return R.ok(sensitiveAccessService.create(dto));
    }

    @GetMapping("/mine")
    @RequireRole({SYS_ADMIN})
    public R<?> mine(@RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(sensitiveAccessService.pageMine(page, size));
        }
        return R.ok(sensitiveAccessService.listMine());
    }

    @GetMapping("/manager")
    @RequireRole({STORE_MGR})
    public R<?> manager(@RequestParam(required = false) Long storeId,
                        @RequestParam(required = false) Integer page,
                        @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(sensitiveAccessService.pageForManager(storeId, page, size));
        }
        return R.ok(sensitiveAccessService.listForManager(storeId));
    }

    @PostMapping("/{id}/approve")
    @RequireRole({STORE_MGR})
    public R<SensitiveAccessRequest> approve(@PathVariable Long id,
                                             @RequestParam(required = false) String comment) {
        return R.ok(sensitiveAccessService.approve(id, comment));
    }

    @PostMapping("/{id}/reject")
    @RequireRole({STORE_MGR})
    public R<SensitiveAccessRequest> reject(@PathVariable Long id,
                                            @RequestParam(required = false) String comment) {
        return R.ok(sensitiveAccessService.reject(id, comment));
    }

    @PostMapping("/{id}/revoke")
    @RequireRole({SYS_ADMIN, STORE_MGR})
    public R<Void> revoke(@PathVariable Long id) {
        sensitiveAccessService.revoke(id);
        return R.ok();
    }
}
