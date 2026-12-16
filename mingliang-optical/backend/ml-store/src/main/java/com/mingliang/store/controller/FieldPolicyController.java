package com.mingliang.store.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.store.dto.FieldPolicyUpdateDTO;
import com.mingliang.store.entity.FieldAccessPolicy;
import com.mingliang.store.entity.FieldPolicyChange;
import com.mingliang.store.service.FieldPolicyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/store/optometry/policies")
@RequiredArgsConstructor
public class FieldPolicyController {

    private final FieldPolicyService fieldPolicyService;

    /**
     * 字段披露策略是平台级隐私治理配置，仅系统管理员可读可改。
     * 总部运营属于经营角色，不参与隐私策略配置（视角与接口严格一一对应）。
     * 管理员自身的 FULL 无法在此配置——只能走「申请→店长审批→限时」的敏感访问流程。
     */
    @GetMapping
    @RequireRole(SYS_ADMIN)
    public R<List<FieldAccessPolicy>> list() {
        return R.ok(fieldPolicyService.list());
    }

    @PostMapping
    @RequireRole(SYS_ADMIN)
    public R<FieldAccessPolicy> update(@Valid @RequestBody FieldPolicyUpdateDTO dto) {
        return R.ok(fieldPolicyService.update(dto));
    }

    @GetMapping("/history")
    @RequireRole(SYS_ADMIN)
    public R<List<FieldPolicyChange>> history() {
        return R.ok(fieldPolicyService.history());
    }
}
