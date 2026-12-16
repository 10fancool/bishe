package com.mingliang.store.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.util.MaskUtils;
import com.mingliang.store.client.UserClient;
import com.mingliang.store.dto.OptometristDTO;
import com.mingliang.store.dto.StaffUserView;
import com.mingliang.store.entity.Optometrist;
import com.mingliang.store.mapper.OptometristMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class OptometristService {

    private final OptometristMapper optometristMapper;
    private final UserClient userClient;
    private final AuditReporter auditReporter;

    /** 列表用于展示，手机号与证件号必须脱敏后返回。 */
    public List<Optometrist> list(Long storeId, String keyword) {
        Long scoped = CurrentUserGuard.resolveStore(storeId);
        List<Optometrist> list = optometristMapper.selectList(Wrappers.<Optometrist>lambdaQuery()
                .eq(scoped != null, Optometrist::getStoreId, scoped)
                .like(keyword != null && !keyword.isBlank(), Optometrist::getName, keyword)
                .orderByAsc(Optometrist::getId));
        list.forEach(this::maskPii);
        return list;
    }

    /** 分页版验光师列表。 */
    public PageResult<Optometrist> page(Long storeId, String keyword, Integer page, Integer size) {
        Long scoped = CurrentUserGuard.resolveStore(storeId);
        Page<Optometrist> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<Optometrist> result = optometristMapper.selectPage(p,
                Wrappers.<Optometrist>lambdaQuery()
                        .eq(scoped != null, Optometrist::getStoreId, scoped)
                        .like(keyword != null && !keyword.isBlank(), Optometrist::getName, keyword)
                        .orderByAsc(Optometrist::getId));
        result.getRecords().forEach(this::maskPii);
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    /** 详情用于展示，同样脱敏。 */
    public Optometrist detail(Long id) {
        Optometrist optometrist = get(id);
        CurrentUserGuard.checkStore(optometrist.getStoreId());
        maskPii(optometrist);
        return optometrist;
    }

    /** 原始档案，仅供服务内部写操作使用，不做脱敏。 */
    public Optometrist get(Long id) {
        Optometrist optometrist = optometristMapper.selectById(id);
        if (optometrist == null) {
            throw new BizException("验光师不存在");
        }
        return optometrist;
    }

    @Transactional(rollbackFor = Exception.class)
    public Optometrist create(OptometristDTO dto) {
        CurrentUserGuard.checkStore(dto.storeId());
        validateUserLink(dto.userId(), dto.storeId(), null);
        Optometrist optometrist = new Optometrist();
        apply(optometrist, dto);
        optometristMapper.insert(optometrist);
        auditReporter.report("OPTOMETRIST_CREATE",
                "新增验光师 #" + optometrist.getId() + " " + optometrist.getName()
                        + "，门店 " + optometrist.getStoreId());
        return optometrist;
    }

    @Transactional(rollbackFor = Exception.class)
    public Optometrist update(Long id, OptometristDTO dto) {
        Optometrist optometrist = get(id);
        // 店长只能改本店验光师；若把档案挪到别的门店，目标门店也必须属于自己。
        CurrentUserGuard.checkStore(optometrist.getStoreId());
        CurrentUserGuard.checkStore(dto.storeId());
        // 列表/详情返回的是脱敏值，前端编辑回传时可能是掩码，不能把掩码写回数据库。
        OptometristDTO safe = dto;
        if (MaskUtils.isMasked(dto.phone()) || MaskUtils.isMasked(dto.certNo())) {
            safe = new OptometristDTO(
                    dto.storeId(), dto.name(),
                    MaskUtils.isMasked(dto.phone()) ? optometrist.getPhone() : dto.phone(),
                    dto.gender(), dto.title(),
                    MaskUtils.isMasked(dto.certNo()) ? optometrist.getCertNo() : dto.certNo(),
                    dto.years(), dto.tags(), dto.intro(), dto.hireDate(), dto.status(),
                    dto.userId());
        }
        validateUserLink(safe.userId(), safe.storeId(), id);
        apply(optometrist, safe);
        optometristMapper.updateById(optometrist);
        auditReporter.report("OPTOMETRIST_UPDATE",
                "编辑验光师 #" + id + " " + optometrist.getName()
                        + "，门店 " + optometrist.getStoreId());
        return optometrist;
    }

    /** 关联/解除关联员工登录账号；userId 为空表示解除关联。 */
    @Transactional(rollbackFor = Exception.class)
    public Optometrist linkUser(Long id, Long userId) {
        Optometrist optometrist = get(id);
        CurrentUserGuard.checkStore(optometrist.getStoreId());
        validateUserLink(userId, optometrist.getStoreId(), id);
        optometrist.setUserId(userId);
        optometristMapper.updateById(optometrist);
        auditReporter.report("OPTOMETRIST_LINK_USER",
                "验光师 #" + id + " " + optometrist.getName()
                        + (userId == null ? " 解除账号关联" : " 关联账号 " + userId));
        return optometrist;
    }

    @Transactional(rollbackFor = Exception.class)
    public void toggleStatus(Long id, Integer status) {
        Optometrist optometrist = get(id);
        CurrentUserGuard.checkStore(optometrist.getStoreId());
        optometrist.setStatus(status);
        optometristMapper.updateById(optometrist);
        auditReporter.report("OPTOMETRIST_STATUS",
                "验光师 #" + id + " " + optometrist.getName()
                        + " 状态改为 " + (status != null && status == 1 ? "在岗" : "离岗"));
    }

    private void apply(Optometrist target, OptometristDTO dto) {
        target.setStoreId(dto.storeId());
        target.setUserId(dto.userId());
        target.setName(dto.name());
        target.setPhone(dto.phone());
        target.setGender(dto.gender() == null ? "女" : dto.gender());
        target.setTitle(dto.title());
        target.setCertNo(dto.certNo());
        target.setYears(dto.years());
        target.setTags(dto.tags());
        target.setIntro(dto.intro());
        target.setHireDate(dto.hireDate());
        target.setStatus(dto.status() == null ? 1 : dto.status());
    }

    private void maskPii(Optometrist optometrist) {
        optometrist.setPhone(MaskUtils.maskPhone(optometrist.getPhone()));
        optometrist.setCertNo(MaskUtils.maskCertNo(optometrist.getCertNo()));
    }

    /**
     * 关联账号必须满足：员工账号、启用、同门店、具备验光师岗位，且未被其他档案占用。
     * 这些规则放在 Service 层，新增/编辑/单独关联三个入口都会走到。
     */
    private void validateUserLink(Long userId, Long storeId, Long selfId) {
        if (userId == null) {
            return;
        }
        R<StaffUserView> result;
        try {
            result = userClient.staff(userId);
        } catch (Exception e) {
            throw new BizException("登录账号校验失败，请确认用户服务可用");
        }
        if (result == null || result.getCode() != 0 || result.getData() == null) {
            throw new BizException(result == null ? "登录账号不存在" : result.getMsg());
        }
        StaffUserView user = result.getData();
        if (user.memberId() != null) {
            throw new BizException("顾客账号不能关联为验光师");
        }
        if (user.status() == null || user.status() != 1) {
            throw new BizException("账号已停用，不能关联");
        }
        if (user.storeId() == null || !user.storeId().equals(storeId)) {
            throw new BizException("账号门店与验光师所属门店不一致");
        }
        if (user.roleCodes() == null || !user.roleCodes().contains("OPTOMETRY")) {
            throw new BizException("账号缺少验光师岗位");
        }
        Long bound = optometristMapper.selectCount(Wrappers.<Optometrist>lambdaQuery()
                .eq(Optometrist::getUserId, userId)
                .ne(selfId != null, Optometrist::getId, selfId));
        if (bound != null && bound > 0) {
            throw new BizException("该登录账号已关联其他验光师档案");
        }
    }
}
