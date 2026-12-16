package com.mingliang.store.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.store.dto.FieldPolicyUpdateDTO;
import com.mingliang.store.entity.FieldAccessPolicy;
import com.mingliang.store.entity.FieldPolicyChange;
import com.mingliang.store.mapper.FieldAccessPolicyMapper;
import com.mingliang.store.mapper.FieldPolicyChangeMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class FieldPolicyService {

    private static final String BUSINESS_OBJECT = RESOURCE_OPTOMETRY;
    private static final Set<String> LEVELS = Set.of("FULL", "MASKED", "HIDDEN");
    private static final Set<String> ROLES = Set.of(
            CONSUMER, SALES, OPTOMETRY, LAB, QC,
            STORE_MGR, ORDER_AUDIT, HQ_OPS, SYS_ADMIN);

    private final FieldAccessPolicyMapper policyMapper;
    private final FieldPolicyChangeMapper changeMapper;
    private final AuditReporter auditReporter;

    public List<FieldAccessPolicy> list() {
        return policyMapper.selectList(Wrappers.<FieldAccessPolicy>lambdaQuery()
                .eq(FieldAccessPolicy::getBusinessObject, BUSINESS_OBJECT)
                .orderByAsc(FieldAccessPolicy::getId));
    }

    public String effectiveLevel(List<String> roles) {
        if (roles == null || roles.isEmpty()) {
            return "HIDDEN";
        }
        List<FieldAccessPolicy> policies = policyMapper.selectList(
                Wrappers.<FieldAccessPolicy>lambdaQuery()
                        .eq(FieldAccessPolicy::getBusinessObject, BUSINESS_OBJECT)
                        .in(FieldAccessPolicy::getRoleCode, roles));
        String best = "HIDDEN";
        for (FieldAccessPolicy policy : policies) {
            if (rank(policy.getAccessLevel()) > rank(best)) {
                best = policy.getAccessLevel();
            }
        }
        return best;
    }

    @Transactional(rollbackFor = Exception.class)
    public FieldAccessPolicy update(FieldPolicyUpdateDTO dto) {
        String roleCode = dto.roleCode().trim().toUpperCase();
        String level = dto.accessLevel().trim().toUpperCase();
        if (!ROLES.contains(roleCode) || !LEVELS.contains(level)) {
            throw new BizException("岗位或披露级别不合法");
        }
        // 防自我提权：不能修改自己所在岗位的披露策略。否则管理员把 SYS_ADMIN 一行改成
        // FULL 就能绕过「申请→店长审批→限时→留痕」的敏感访问流程，最小披露形同虚设。
        if (UserContext.roles().contains(roleCode)) {
            throw new BizException(403, "不能修改自己所在岗位的披露策略，请通过敏感访问审批流程获取临时查看权限");
        }
        FieldAccessPolicy policy = policyMapper.selectOne(
                Wrappers.<FieldAccessPolicy>lambdaQuery()
                        .eq(FieldAccessPolicy::getBusinessObject, BUSINESS_OBJECT)
                        .eq(FieldAccessPolicy::getRoleCode, roleCode)
                        .last("limit 1"));
        String oldLevel = policy == null ? null : policy.getAccessLevel();
        int version = policy == null || policy.getVersion() == null ? 1 : policy.getVersion() + 1;
        if (policy == null) {
            policy = new FieldAccessPolicy();
            policy.setBusinessObject(BUSINESS_OBJECT);
            policy.setRoleCode(roleCode);
            policy.setAccessLevel(level);
            policy.setVersion(version);
            policy.setUpdatedBy(actorName());
            policy.setUpdateTime(LocalDateTime.now());
            policyMapper.insert(policy);
        } else {
            policy.setAccessLevel(level);
            policy.setVersion(version);
            policy.setUpdatedBy(actorName());
            policy.setUpdateTime(LocalDateTime.now());
            policyMapper.updateById(policy);
        }

        FieldPolicyChange change = new FieldPolicyChange();
        change.setPolicyId(policy.getId());
        change.setRoleCode(roleCode);
        change.setOldLevel(oldLevel);
        change.setNewLevel(level);
        change.setVersion(version);
        change.setChangedBy(actorName());
        change.setReason(dto.reason().trim());
        changeMapper.insert(change);

        auditReporter.report("FIELD_POLICY_UPDATE",
                "岗位 " + roleCode + " 披露级别 " + (oldLevel == null ? "未配置" : oldLevel)
                        + " → " + level + "，原因：" + dto.reason().trim());
        return policy;
    }

    public List<FieldPolicyChange> history() {
        return changeMapper.selectList(Wrappers.<FieldPolicyChange>lambdaQuery()
                .orderByDesc(FieldPolicyChange::getId)
                .last("limit 100"));
    }

    private int rank(String level) {
        return switch (level == null ? "HIDDEN" : level) {
            case "FULL" -> 3;
            case "MASKED" -> 2;
            default -> 1;
        };
    }

    private String actorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }
}
