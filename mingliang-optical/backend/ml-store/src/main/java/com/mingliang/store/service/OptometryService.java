package com.mingliang.store.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.store.client.MemberScopeGuard;
import com.mingliang.store.client.NotifyClient;
import com.mingliang.store.dto.OptometryDTO;
import com.mingliang.store.entity.OptometryRecord;
import com.mingliang.store.entity.RxShareGrant;
import com.mingliang.store.entity.SensitiveAccessLog;
import com.mingliang.store.mapper.OptometryRecordMapper;
import com.mingliang.store.mapper.RxShareGrantMapper;
import com.mingliang.store.mapper.SensitiveAccessLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
@RequiredArgsConstructor
public class OptometryService {

    /** 处方默认有效期（月）：成人常规 12 个月，儿童更短，后续可按人群细化 */
    private static final int VALID_MONTHS = 12;

    private final OptometryRecordMapper recordMapper;
    private final PrescriptionQcService qcService;
    private final SensitiveAccessLogMapper accessLogMapper;
    private final FieldPolicyService fieldPolicyService;
    private final RxShareGrantMapper shareGrantMapper;
    private final AuditReporter auditReporter;
    private final NotifyClient notifyClient;
    private final MemberScopeGuard memberScopeGuard;

    public OptometryRecord create(OptometryDTO dto) {
        CurrentUserGuard.checkMember(dto.memberId());
        CurrentUserGuard.checkStore(dto.storeId());
        // 员工开单：会员必须归本店或尚未开卡，防止跨店建档
        memberScopeGuard.checkServiceable(dto.memberId(), dto.storeId());

        OptometryRecord record = new OptometryRecord();
        record.setRecordNo(generateNo());
        applyDto(record, dto);
        markOwner(record);
        record.setFormStatus("SUBMITTED");
        record.setVersion(1);

        // 处方质控：命中高风险规则则进入复核队列
        PrescriptionQcService.QcResult qc = qcService.evaluate(record);
        applyQc(record, qc);

        recordMapper.insert(record);
        notifyPendingReview(record);
        return record;
    }

    /**
     * 保存验光草稿。draftId 为空时创建新草稿，否则按 version 乐观更新。
     * 草稿只有创建账号可以继续编辑，共享终端切换人员后不会串用。
     */
    @Transactional(rollbackFor = Exception.class)
    public OptometryRecord saveDraft(OptometryDTO dto) {
        CurrentUserGuard.checkMember(dto.memberId());
        CurrentUserGuard.checkStore(dto.storeId());
        // 草稿同样写会员档案，新建和改会员都要校验归属
        memberScopeGuard.checkServiceable(dto.memberId(), dto.storeId());

        OptometryRecord record;
        if (dto.draftId() == null) {
            record = new OptometryRecord();
            record.setRecordNo(generateNo());
            record.setFormStatus("DRAFT");
            record.setVersion(1);
            record.setRiskLevel("NORMAL");
            record.setRiskReason(null);
            record.setReviewStatus("NOT_REQUIRED");
            applyDto(record, dto);
            markOwner(record);
            recordMapper.insert(record);
            return record;
        }

        record = recordMapper.selectById(dto.draftId());
        if (record == null) {
            throw new BizException("草稿不存在");
        }
        if (!"DRAFT".equals(record.getFormStatus())) {
            throw new BizException("该记录已提交，不能继续保存为草稿");
        }
        if (record.getOwnerUserId() == null || !record.getOwnerUserId().equals(UserContext.userId())) {
            throw new BizException(403, "不能编辑其他账号的草稿");
        }
        if (dto.version() == null || !dto.version().equals(record.getVersion())) {
            throw new BizException(409, "草稿已被其他页面更新，请刷新后比较内容");
        }

        applyDto(record, dto);
        record.setLastModifiedBy(operatorName());
        int changed = recordMapper.updateDraft(record);
        if (changed == 0) {
            throw new BizException(409, "草稿版本冲突，请刷新后重试");
        }
        record.setVersion(record.getVersion() + 1);
        record.setUpdateTime(LocalDateTime.now());
        return record;
    }

    @Transactional(rollbackFor = Exception.class)
    public OptometryRecord submitDraft(Long id, Integer version) {
        OptometryRecord record = recordMapper.selectById(id);
        if (record == null) {
            throw new BizException("草稿不存在");
        }
        if (!"DRAFT".equals(record.getFormStatus())) {
            throw new BizException("该验光单已提交");
        }
        if (record.getOwnerUserId() == null || !record.getOwnerUserId().equals(UserContext.userId())) {
            throw new BizException(403, "不能提交其他账号的草稿");
        }
        if (version == null || !version.equals(record.getVersion())) {
            throw new BizException(409, "草稿版本已变化，请刷新后再次提交");
        }
        CurrentUserGuard.checkMember(record.getMemberId());
        CurrentUserGuard.checkStore(record.getStoreId());

        PrescriptionQcService.QcResult qc = qcService.evaluate(record);
        applyQc(record, qc);
        record.setLastModifiedBy(operatorName());
        int changed = recordMapper.submitDraft(record);
        if (changed == 0) {
            throw new BizException(409, "草稿已被其他人更新，请刷新后重试");
        }
        record.setFormStatus("SUBMITTED");
        record.setVersion(record.getVersion() + 1);
        record.setUpdateTime(LocalDateTime.now());
        notifyPendingReview(record);
        return record;
    }

    public List<OptometryRecord> myDrafts() {
        Long userId = UserContext.userId();
        if (userId == null) {
            return List.of();
        }
        return recordMapper.selectList(Wrappers.<OptometryRecord>lambdaQuery()
                .eq(OptometryRecord::getOwnerUserId, userId)
                .eq(OptometryRecord::getFormStatus, "DRAFT")
                .orderByDesc(OptometryRecord::getUpdateTime)
                .orderByDesc(OptometryRecord::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public void discardDraft(Long id) {
        Long userId = UserContext.userId();
        if (userId == null || recordMapper.discardDraft(id, userId) == 0) {
            throw new BizException(403, "草稿不存在或不属于当前账号");
        }
    }

    /**
     * 历史纠正采用新增版本，原记录保持只读，订单仍绑定原处方版本。
     */
    @Transactional(rollbackFor = Exception.class)
    public OptometryRecord correct(Long sourceId, OptometryDTO dto, String reason) {
        OptometryRecord source = recordMapper.selectOne(Wrappers.<OptometryRecord>lambdaQuery()
                .eq(OptometryRecord::getId, sourceId).last("FOR UPDATE"));
        if (source == null || "DRAFT".equals(source.getFormStatus())) {
            throw new BizException("原始验光单不存在或尚未提交");
        }
        CurrentUserGuard.checkMember(source.getMemberId());
        CurrentUserGuard.checkStore(source.getStoreId());
        if (reason == null || reason.isBlank()) {
            throw new BizException("更正历史处方必须填写原因");
        }
        if (!source.getMemberId().equals(dto.memberId())) {
            throw new BizException("更正版本不能更换会员");
        }
        // 新版本可以沿用原门店，但不能把更正记录写到另一家门店。
        CurrentUserGuard.checkStore(dto.storeId());
        if (dto.storeId() != null && !dto.storeId().equals(source.getStoreId())) {
            throw new BizException(403, "更正版本不能更换门店");
        }
        memberScopeGuard.checkServiceable(source.getMemberId(),
                dto.storeId() != null ? dto.storeId() : source.getStoreId());
        Long corrected = recordMapper.selectCount(Wrappers.<OptometryRecord>lambdaQuery()
                .eq(OptometryRecord::getSupersedesId, sourceId));
        if (corrected != null && corrected > 0) {
            throw new BizException("该验光单已有更正版本，请从最新版本继续");
        }

        OptometryRecord record = new OptometryRecord();
        record.setRecordNo(generateNo());
        applyDto(record, dto);
        if (record.getStoreId() == null) {
            record.setStoreId(source.getStoreId());
        }
        record.setFormStatus("SUBMITTED");
        record.setVersion(1);
        record.setSupersedesId(sourceId);
        record.setCorrectionReason(reason.trim());
        markOwner(record);
        PrescriptionQcService.QcResult qc = qcService.evaluate(record);
        applyQc(record, qc);
        recordMapper.insert(record);
        notifyPendingReview(record);
        auditReporter.report("RX_CORRECT",
                "历史处方更正 " + record.getRecordNo() + "，原始单 " + source.getRecordNo()
                        + "，原因：" + reason.trim());
        return record;
    }

    public List<OptometryRecord> listByMember(Long memberId) {
        // 消费者只能查自己的验光报告
        CurrentUserGuard.checkMember(memberId);
        LambdaQueryWrapper<OptometryRecord> query = Wrappers.<OptometryRecord>lambdaQuery()
                .eq(OptometryRecord::getMemberId, memberId)
                .and(q -> q.isNull(OptometryRecord::getFormStatus)
                        .or().ne(OptometryRecord::getFormStatus, "DRAFT"))
                .orderByDesc(OptometryRecord::getExamDate);
        if (!CurrentUserGuard.isConsumer()) {
            Long scoped = CurrentUserGuard.resolveStore(null);
            if (scoped != null) {
                query.eq(OptometryRecord::getStoreId, scoped);
            }
        }
        return history(recordMapper.selectList(query));
    }

    private List<OptometryRecord> history(List<OptometryRecord> records) {
        if (records.isEmpty()) return records;
        var superseded = recordMapper.selectList(Wrappers.<OptometryRecord>lambdaQuery()
                .select(OptometryRecord::getSupersedesId)
                .in(OptometryRecord::getSupersedesId, records.stream().map(OptometryRecord::getId).toList()))
                .stream().map(OptometryRecord::getSupersedesId).collect(java.util.stream.Collectors.toSet());
        records.forEach(r -> r.setSuperseded(superseded.contains(r.getId())));
        String level = fieldPolicyService.effectiveLevel(UserContext.roles());
        return records.stream().map(r -> disclose(r, level)).toList();
    }

    /** 分页版会员验光历史：一个会员多年记录也会增长。 */
    public PageResult<OptometryRecord> pageByMember(Long memberId, Integer page, Integer size) {
        CurrentUserGuard.checkMember(memberId);
        Page<OptometryRecord> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        LambdaQueryWrapper<OptometryRecord> query = Wrappers.<OptometryRecord>lambdaQuery()
                .eq(OptometryRecord::getMemberId, memberId)
                .and(q -> q.isNull(OptometryRecord::getFormStatus)
                        .or().ne(OptometryRecord::getFormStatus, "DRAFT"))
                .orderByDesc(OptometryRecord::getExamDate);
        if (!CurrentUserGuard.isConsumer()) {
            Long scoped = CurrentUserGuard.resolveStore(null);
            if (scoped != null) {
                query.eq(OptometryRecord::getStoreId, scoped);
            }
        }
        Page<OptometryRecord> result = recordMapper.selectPage(p, query);
        return PageResult.of(result.getTotal(), history(result.getRecords()));
    }

    /**
     * 当前登录会员最近一次已提交的验光单。
     * 会员身份从登录上下文取，不接受调用方传入，避免越权查看他人处方。
     */
    public OptometryRecord latestForCurrentMember() {
        Long memberId = UserContext.memberId();
        if (memberId == null) {
            throw new BizException(403, "当前账号未关联会员档案，无法查询验光记录");
        }
        List<OptometryRecord> list = recordMapper.selectList(
                Wrappers.<OptometryRecord>lambdaQuery()
                        .eq(OptometryRecord::getMemberId, memberId)
                        .ne(OptometryRecord::getFormStatus, "DRAFT")
                        .orderByDesc(OptometryRecord::getExamDate)
                        .orderByDesc(OptometryRecord::getId)
                        .last("limit 1"));
        if (list.isEmpty()) {
            throw new BizException("暂无已提交的验光记录，请先到店完成验光");
        }
        return list.get(0);
    }

    /** 顾客为本人处方签发 30 分钟有效的跨店调阅码。 */
    public Map<String, Object> createShareGrant(Long id) {
        if (!CurrentUserGuard.isConsumer()) {
            throw new BizException(403, "仅顾客本人可以签发跨店调阅授权");
        }
        OptometryRecord record = recordMapper.selectById(id);
        if (record == null || "DRAFT".equals(record.getFormStatus())) {
            throw new BizException("验光单不存在或尚未提交");
        }
        CurrentUserGuard.checkMember(record.getMemberId());
        if (record.getValidUntil() != null && record.getValidUntil().isBefore(LocalDate.now())) {
            throw new BizException("处方已过期，不能签发调阅授权");
        }
        RxShareGrant grant = new RxShareGrant();
        grant.setGrantCode(generateShareCode());
        grant.setRecordId(record.getId());
        grant.setMemberId(record.getMemberId());
        grant.setSourceStoreId(record.getStoreId());
        grant.setExpiresAt(LocalDateTime.now().plusMinutes(30));
        grant.setCreateTime(LocalDateTime.now());
        shareGrantMapper.insert(grant);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", grant.getGrantCode());
        result.put("recordId", record.getId());
        result.put("recordNo", record.getRecordNo());
        result.put("expiresAt", grant.getExpiresAt());
        return result;
    }

    /** 他店员工凭顾客出示的调阅码获得限时只读权限。 */
    @Transactional(rollbackFor = Exception.class)
    public OptometryRecord redeemShareGrant(String code, Long requestedStoreId) {
        CurrentUserGuard.requireAnyRole(SALES, OPTOMETRY, LAB, QC, STORE_MGR, ORDER_AUDIT, HQ_OPS, SYS_ADMIN);
        if (code == null || !code.matches("(?i)[A-HJ-NP-Z2-9]{10}")) {
            throw new BizException("请输入顾客出示的 10 位有效调阅码");
        }
        RxShareGrant grant = shareGrantMapper.selectOne(Wrappers.<RxShareGrant>lambdaQuery()
                .eq(RxShareGrant::getGrantCode, code.trim().toUpperCase()));
        if (grant == null || !grant.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new BizException("调阅码不存在或已过期，请让顾客重新生成");
        }
        Long targetStoreId = CurrentUserGuard.isPrivileged() && requestedStoreId != null
                ? requestedStoreId : UserContext.storeId();
        if (targetStoreId == null) {
            throw new BizException(400, "总部账号调阅时请指定目标门店");
        }
        if (targetStoreId.equals(grant.getSourceStoreId())) {
            throw new BizException("该处方已属于本店，无需跨店授权");
        }
        if (grant.getUsedAt() != null
                && (!targetStoreId.equals(grant.getTargetStoreId())
                || !UserContext.userId().equals(grant.getTargetUserId()))) {
            throw new BizException(409, "该调阅码已被其他员工使用，请让顾客重新生成");
        }
        if (grant.getUsedAt() == null) {
            grant.setTargetStoreId(targetStoreId);
            grant.setTargetUserId(UserContext.userId());
            grant.setUsedAt(LocalDateTime.now());
            int changed = shareGrantMapper.update(grant, Wrappers.<RxShareGrant>lambdaUpdate()
                    .eq(RxShareGrant::getId, grant.getId()).isNull(RxShareGrant::getUsedAt)
                    .gt(RxShareGrant::getExpiresAt, LocalDateTime.now()));
            if (changed != 1) throw new BizException(409, "调阅码已使用或已过期");
        }
        OptometryRecord record = recordMapper.selectById(grant.getRecordId());
        if (record == null) throw new BizException("授权对应的验光单不存在");
        auditCrossStoreView(record, targetStoreId);
        return applyDisclosure(record, true);
    }

    public OptometryRecord getById(Long id) {
        OptometryRecord record = recordMapper.selectById(id);
        if (record == null) {
            throw new BizException("验光单不存在");
        }
        CurrentUserGuard.checkMember(record.getMemberId());
        RxShareGrant crossStoreGrant = validCrossStoreGrant(record);
        if (crossStoreGrant == null) {
            CurrentUserGuard.checkStore(record.getStoreId());
        } else {
            auditCrossStoreView(record, crossStoreGrant.getTargetStoreId());
        }
        if ("DRAFT".equals(record.getFormStatus())
                && (record.getOwnerUserId() == null
                || !record.getOwnerUserId().equals(UserContext.userId()))) {
            throw new BizException(403, "不能查看其他账号的草稿");
        }
        boolean supportAccess = CurrentUserGuard.hasResourceGrant(
                "RX_VIEW_SENSITIVE", RESOURCE_OPTOMETRY, record.getId(), record.getStoreId());
        if (supportAccess) {
            SensitiveAccessLog log = new SensitiveAccessLog();
            log.setUserId(UserContext.userId());
            log.setUsername(operatorName());
            log.setResourceType(RESOURCE_OPTOMETRY);
            log.setResourceId(record.getId());
            log.setStoreId(record.getStoreId());
            log.setPurpose("限时支持会话查看");
            accessLogMapper.insert(log);
        }
        record.setSuperseded(recordMapper.selectCount(Wrappers.<OptometryRecord>lambdaQuery()
                .eq(OptometryRecord::getSupersedesId, id)) > 0);
        return applyDisclosure(record, crossStoreGrant != null);
    }

    private RxShareGrant validCrossStoreGrant(OptometryRecord record) {
        if (CurrentUserGuard.isConsumer() || UserContext.userId() == null || UserContext.storeId() == null) {
            return null;
        }
        return shareGrantMapper.selectOne(Wrappers.<RxShareGrant>lambdaQuery()
                .eq(RxShareGrant::getRecordId, record.getId())
                .eq(RxShareGrant::getTargetStoreId, UserContext.storeId())
                .eq(RxShareGrant::getTargetUserId, UserContext.userId())
                .isNotNull(RxShareGrant::getUsedAt)
                .gt(RxShareGrant::getExpiresAt, LocalDateTime.now())
                .orderByDesc(RxShareGrant::getId)
                .last("limit 1"));
    }

    private void auditCrossStoreView(OptometryRecord record, Long targetStoreId) {
        auditReporter.report("CROSS_STORE_RX_VIEW",
                "调阅门店 " + targetStoreId + "，员工 " + operatorName()
                        + "，原门店 " + record.getStoreId() + "，处方号 " + record.getRecordNo());
    }

    private String generateShareCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder code = new StringBuilder();
            for (int i = 0; i < 10; i++) {
                code.append(chars.charAt(ThreadLocalRandom.current().nextInt(chars.length())));
            }
            Long count = shareGrantMapper.selectCount(Wrappers.<RxShareGrant>lambdaQuery()
                    .eq(RxShareGrant::getGrantCode, code.toString()));
            if (count == null || count == 0) return code.toString();
        }
        throw new BizException("调阅码生成失败，请稍后重试");
    }

    private LambdaQueryWrapper<OptometryRecord> reviewQuery() {
        Long scope = CurrentUserGuard.resolveStore(null);
        return Wrappers.<OptometryRecord>lambdaQuery()
                .eq(OptometryRecord::getReviewStatus, "PENDING")
                .eq(scope != null, OptometryRecord::getStoreId, scope)
                .and(q -> q.isNull(OptometryRecord::getFormStatus)
                        .or().eq(OptometryRecord::getFormStatus, "SUBMITTED"))
                .orderByAsc(OptometryRecord::getId);
    }

    public List<OptometryRecord> pendingReview() {
        return history(recordMapper.selectList(reviewQuery()));
    }

    public PageResult<OptometryRecord> pagePendingReview(Integer page, Integer size) {
        Page<OptometryRecord> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        var query = reviewQuery();
        Page<OptometryRecord> result = recordMapper.selectPage(p, query);
        return PageResult.of(result.getTotal(), history(result.getRecords()));
    }

    /**
     * 处方复核（临床质控动作）。
     *
     * 权限口径（唯一真相源见 docs/权限矩阵.md）：
     * - 只有店长（STORE_MGR）或获得本单据 RX_REVIEW 授权的员工可以复核；
     * - 总部运营与系统管理员即使拥有全局数据权限，也不能执行临床复核——可查看
     *   待复核队列督办进度，但临床职责与经营/技术职责分离；
     * - 复核人不得与原验光师为同一账号（本人不得自审）。
     */
    @Transactional(rollbackFor = Exception.class)
    public OptometryRecord review(Long id, boolean pass, String remark) {
        OptometryRecord record = recordMapper.selectById(id);
        if (record == null) {
            throw new BizException("验光单不存在");
        }
        List<String> roles = UserContext.roles();
        boolean roleAllowed = roles.contains(STORE_MGR);
        boolean scopedAllowed = CurrentUserGuard.hasResourceGrant(
                "RX_REVIEW", RESOURCE_OPTOMETRY, record.getId(), record.getStoreId());
        if (!roleAllowed && !scopedAllowed) {
            throw new BizException(403, "只有店长或获指定单据授权的员工可以复核");
        }
        CurrentUserGuard.checkStore(record.getStoreId());
        if (!"PENDING".equals(record.getReviewStatus())) {
            throw new BizException("该处方不在待复核状态");
        }
        String trimmed = remark == null ? null : remark.trim();
        if (!pass && (trimmed == null || trimmed.isBlank())) {
            throw new BizException("驳回处方必须填写原因");
        }
        if (record.getOwnerUserId() != null && record.getOwnerUserId().equals(UserContext.userId())) {
            throw new BizException(403, "复核人不得与原验光师为同一账号");
        }

        record.setReviewStatus(pass ? "APPROVED" : "REJECTED");
        record.setReviewRemark(trimmed);
        record.setReviewer(UserContext.get() == null ? "system" : UserContext.get().getUsername());
        record.setReviewTime(LocalDateTime.now());
        int originalVersion = record.getVersion();
        record.setVersion(originalVersion + 1);
        int rows = recordMapper.update(record, Wrappers.<OptometryRecord>lambdaUpdate()
                .eq(OptometryRecord::getId, id).eq(OptometryRecord::getVersion, originalVersion)
                .eq(OptometryRecord::getReviewStatus, "PENDING"));
        if (rows != 1) throw new BizException(409, "处方已被处理，请刷新");
        auditReporter.report("RX_REVIEW", "处方 " + record.getRecordNo()
                + (pass ? " 复核通过" : " 复核驳回，原因：" + trimmed));
        return applyDisclosure(record);
    }

    private void applyQc(OptometryRecord record, PrescriptionQcService.QcResult qc) {
        record.setRiskLevel(qc.riskLevel());
        record.setRiskReason(qc.riskReason());
        record.setReviewStatus(qc.reviewStatus());
        record.setFittingFlag(qc.fittingFlag());
    }

    private void applyDto(OptometryRecord record, OptometryDTO dto) {
        record.setMemberId(dto.memberId());
        record.setStoreId(dto.storeId() != null ? dto.storeId() : UserContext.storeId());
        record.setOptometristId(dto.optometristId());
        record.setExamDate(dto.examDate());
        // 处方有效期：默认验光日 +12 个月（成人常规），可由入参覆盖
        record.setValidUntil(dto.validUntil() != null
                ? dto.validUntil()
                : (dto.examDate() == null ? null : dto.examDate().plusMonths(VALID_MONTHS)));

        // 统一换算成负柱镜写法后再落库：正负柱镜是同一光学结果，
        // 混存会让质控阈值、加工参数和统计口径同时失真。
        PrescriptionNormalizer.Eye od = PrescriptionNormalizer.toNegativeCylinder(
                dto.odSph(), dto.odCyl(), dto.odAxis());
        record.setOdSph(od.sph());
        record.setOdCyl(od.cyl());
        record.setOdAxis(od.axis());
        record.setOdAdd(dto.odAdd());
        record.setOdVa(dto.odVa());

        PrescriptionNormalizer.Eye os = PrescriptionNormalizer.toNegativeCylinder(
                dto.osSph(), dto.osCyl(), dto.osAxis());
        record.setOsSph(os.sph());
        record.setOsCyl(os.cyl());
        record.setOsAxis(os.axis());
        record.setOsAdd(dto.osAdd());
        record.setOsVa(dto.osVa());

        // 单眼瞳距才是加工依据。只填了双眼瞳距时按对称拆分，
        // 只填了单眼时反推双眼，两个方向都补齐，避免下游拿到空值。
        BigDecimal pdOd = dto.pdOd();
        BigDecimal pdOs = dto.pdOs();
        BigDecimal pd = dto.pd();
        if (pd == null && pdOd != null && pdOs != null) {
            pd = pdOd.add(pdOs);
        }
        if (pd != null && (pdOd == null || pdOs == null)) {
            BigDecimal half = pd.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
            pdOd = pdOd != null ? pdOd : half;
            pdOs = pdOs != null ? pdOs : half;
        }
        record.setPd(pd);
        record.setPdOd(pdOd);
        record.setPdOs(pdOs);
        record.setPhOd(dto.phOd());
        record.setPhOs(dto.phOs());
        record.setIopOd(dto.iopOd());
        record.setIopOs(dto.iopOs());

        record.setExamType(dto.examType());
        record.setRemark(dto.remark());
    }

    private void markOwner(OptometryRecord record) {
        record.setOwnerUserId(UserContext.userId());
        record.setOwnerName(operatorName());
        record.setLastModifiedBy(operatorName());
        record.setUpdateTime(LocalDateTime.now());
    }

    private String operatorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }

    /**
     * 最小披露：总部和系统管理员默认可查看业务状态，但不能直接获得完整
     * 屈光、眼压、瞳距等敏感健康字段。验光、店长和质检岗位保留业务必需明细。
     */
    private OptometryRecord applyDisclosure(OptometryRecord record) {
        return applyDisclosure(record, false);
    }

    private OptometryRecord applyDisclosure(OptometryRecord record, boolean crossStoreAuthorized) {
        if (record == null) {
            return null;
        }
        if (crossStoreAuthorized) {
            record.setDisclosureLevel("FULL");
            return record;
        }
        return disclose(record, fieldPolicyService.effectiveLevel(UserContext.roles()));
    }

    private OptometryRecord disclose(OptometryRecord record, String defaultLevel) {
        boolean supportAccess = CurrentUserGuard.hasResourceGrant(
                "RX_VIEW_SENSITIVE", RESOURCE_OPTOMETRY, record.getId(), record.getStoreId());
        String level = supportAccess ? "FULL" : defaultLevel;
        record.setDisclosureLevel(level);
        if ("FULL".equals(level)) {
            return record;
        }

        record.setOdSph(null);
        record.setOdCyl(null);
        record.setOdAxis(null);
        record.setOdAdd(null);
        record.setOdVa(null);
        record.setOsSph(null);
        record.setOsCyl(null);
        record.setOsAxis(null);
        record.setOsAdd(null);
        record.setOsVa(null);
        // 单眼瞳距同样是加工依据：漏置空会让脱敏角色通过 pdOd + pdOs 还原双眼瞳距
        record.setPd(null);
        record.setPdOd(null);
        record.setPdOs(null);
        record.setPhOd(null);
        record.setPhOs(null);
        record.setIopOd(null);
        record.setIopOs(null);
        record.setRemark("MASKED".equals(level) ? "敏感验光参数已脱敏" : "敏感验光数据已隐藏");
        record.setRiskReason("MASKED".equals(level) ? "敏感验光参数已脱敏" : "敏感验光数据已隐藏");
        return record;
    }

    /** 高风险处方进入复核队列时通知门店店长；通知失败不影响验光单落库。 */
    private void notifyPendingReview(OptometryRecord record) {
        if (!"PENDING".equals(record.getReviewStatus()) || record.getStoreId() == null) {
            return;
        }
        try {
            notifyClient.staffPush(new NotifyClient.StaffNotifyDTO(
                    record.getStoreId(),
                    List.of(STORE_MGR),
                    "高风险处方待复核",
                    "验光单 " + record.getRecordNo() + " 已提交，等待店长复核。",
                    "RX_REVIEW",
                    record.getRecordNo()));
        } catch (Exception e) {
            log.warn("处方复核通知发送失败 recordNo={}: {}", record.getRecordNo(), e.getMessage());
        }
    }

    private String generateNo() {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        return "RX" + date + ThreadLocalRandom.current().nextInt(100000, 999999);
    }

    public Map<Long, String> displayNumbers(List<Long> ids) {
        Long scope = CurrentUserGuard.resolveStore(null);
        var query = Wrappers.<OptometryRecord>lambdaQuery()
                .select(OptometryRecord::getId, OptometryRecord::getRecordNo)
                .in(OptometryRecord::getId, ids)
                .eq(CurrentUserGuard.isConsumer(), OptometryRecord::getMemberId, UserContext.memberId())
                .and(q -> q.isNull(OptometryRecord::getFormStatus).or().ne(OptometryRecord::getFormStatus, "DRAFT"));
        if (scope != null) {
            List<Long> shared = shareGrantMapper.selectList(Wrappers.<RxShareGrant>lambdaQuery()
                    .select(RxShareGrant::getRecordId).in(RxShareGrant::getRecordId, ids)
                    .eq(RxShareGrant::getTargetStoreId, scope)
                    .eq(RxShareGrant::getTargetUserId, UserContext.userId())
                    .isNotNull(RxShareGrant::getUsedAt)
                    .gt(RxShareGrant::getExpiresAt, LocalDateTime.now()))
                    .stream().map(RxShareGrant::getRecordId).toList();
            query.and(q -> q.eq(OptometryRecord::getStoreId, scope)
                    .or(!shared.isEmpty()).in(!shared.isEmpty(), OptometryRecord::getId, shared));
        }
        return recordMapper.selectList(query).stream()
                .collect(java.util.stream.Collectors.toMap(OptometryRecord::getId, OptometryRecord::getRecordNo));
    }
}
