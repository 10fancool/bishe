package com.mingliang.user.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.user.client.NotifyClient;
import com.mingliang.user.client.StoreClient;
import com.mingliang.user.dto.SensitiveAccessRequestDTO;
import com.mingliang.user.entity.SensitiveAccessRequest;
import com.mingliang.user.entity.SysResourceGrant;
import com.mingliang.user.mapper.SensitiveAccessRequestMapper;
import com.mingliang.user.mapper.SysResourceGrantMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SensitiveAccessService {

    private final SensitiveAccessRequestMapper requestMapper;
    private final SysResourceGrantMapper grantMapper;
    private final AuditService auditService;
    private final StoreClient storeClient;
    private final NotifyClient notifyClient;

    @Transactional(rollbackFor = Exception.class)
    public SensitiveAccessRequest create(SensitiveAccessRequestDTO dto) {
        if (!RESOURCE_OPTOMETRY.equalsIgnoreCase(dto.targetType())) {
            throw new BizException("当前仅支持申请查看指定验光单");
        }
        R<Map<String, Object>> rx;
        try {
            rx = storeClient.optometry(dto.targetId());
        } catch (Exception e) {
            throw new BizException(503, "验光单归属校验服务暂不可用，请稍后重试");
        }
        if (rx == null || rx.getCode() != 0 || rx.getData() == null) {
            throw new BizException("目标验光单不存在或不可访问");
        }
        Object actualStoreId = rx.getData().get("storeId");
        if (actualStoreId == null
                || !String.valueOf(dto.storeId()).equals(String.valueOf(actualStoreId))) {
            throw new BizException(403, "目标验光单不属于申请门店");
        }
        long pending = requestMapper.selectCount(Wrappers.<SensitiveAccessRequest>lambdaQuery()
                .eq(SensitiveAccessRequest::getRequesterUserId, UserContext.userId())
                .eq(SensitiveAccessRequest::getTargetType, RESOURCE_OPTOMETRY)
                .eq(SensitiveAccessRequest::getTargetId, dto.targetId())
                .eq(SensitiveAccessRequest::getStatus, "PENDING"));
        if (pending > 0) {
            throw new BizException("该验光单已有待审批的访问申请");
        }

        SensitiveAccessRequest request = new SensitiveAccessRequest();
        request.setRequesterUserId(UserContext.userId());
        request.setRequesterName(actorName());
        request.setTargetType(RESOURCE_OPTOMETRY);
        request.setTargetId(dto.targetId());
        request.setStoreId(dto.storeId());
        request.setTicketNo(dto.ticketNo().trim());
        request.setReason(dto.reason().trim());
        request.setRequestedMinutes(dto.minutes());
        request.setStatus("PENDING");
        requestMapper.insert(request);
        try {
            notifyClient.staffPush(new NotifyClient.StaffNotifyDTO(
                    request.getStoreId(),
                    List.of(STORE_MGR),
                    "新的敏感访问申请",
                    "支持工单 " + request.getTicketNo() + " 申请查看验光单 #"
                            + request.getTargetId() + "，请审批。",
                    "SENSITIVE_ACCESS",
                    String.valueOf(request.getId())));
        } catch (Exception ignored) {
            // 审批通知失败不影响申请单落库，店长仍可在审批页看到。
        }
        audit(request, "ACCESS_REQUEST",
                "申请查看验光单 #" + dto.targetId() + "，工单 " + dto.ticketNo()
                        + "，目的：" + dto.reason());
        return request;
    }

    public List<SensitiveAccessRequest> listForManager(Long storeId) {
        Long scopedStore = UserContext.storeId();
        if (scopedStore == null || (storeId != null && !scopedStore.equals(storeId))) {
            throw new BizException(403, "只能查看本门店的敏感访问申请");
        }
        expireStale();
        return requestMapper.selectList(Wrappers.<SensitiveAccessRequest>lambdaQuery()
                .eq(SensitiveAccessRequest::getStoreId, scopedStore)
                .orderByAsc(SensitiveAccessRequest::getStatus)
                .orderByDesc(SensitiveAccessRequest::getId));
    }

    /** 分页版店长审批列表。 */
    public PageResult<SensitiveAccessRequest> pageForManager(Long storeId, Integer page, Integer size) {
        Long scopedStore = UserContext.storeId();
        if (scopedStore == null || (storeId != null && !scopedStore.equals(storeId))) {
            throw new BizException(403, "只能查看本门店的敏感访问申请");
        }
        expireStale();
        Page<SensitiveAccessRequest> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<SensitiveAccessRequest> result = requestMapper.selectPage(p,
                Wrappers.<SensitiveAccessRequest>lambdaQuery()
                        .eq(SensitiveAccessRequest::getStoreId, scopedStore)
                        .orderByAsc(SensitiveAccessRequest::getStatus)
                        .orderByDesc(SensitiveAccessRequest::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    public List<SensitiveAccessRequest> listMine() {
        expireStale();
        return requestMapper.selectList(Wrappers.<SensitiveAccessRequest>lambdaQuery()
                .eq(SensitiveAccessRequest::getRequesterUserId, UserContext.userId())
                .orderByDesc(SensitiveAccessRequest::getId));
    }

    /** 分页版我的访问申请。 */
    public PageResult<SensitiveAccessRequest> pageMine(Integer page, Integer size) {
        expireStale();
        Page<SensitiveAccessRequest> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<SensitiveAccessRequest> result = requestMapper.selectPage(p,
                Wrappers.<SensitiveAccessRequest>lambdaQuery()
                        .eq(SensitiveAccessRequest::getRequesterUserId, UserContext.userId())
                        .orderByDesc(SensitiveAccessRequest::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    @Transactional(rollbackFor = Exception.class)
    public SensitiveAccessRequest approve(Long id, String comment) {
        SensitiveAccessRequest request = requirePending(id);
        if (request.getRequesterUserId().equals(UserContext.userId())) {
            throw new BizException(403, "不能审批自己提交的访问申请");
        }
        if (UserContext.storeId() == null || !UserContext.storeId().equals(request.getStoreId())) {
            throw new BizException(403, "只能审批本门店的敏感访问申请");
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = now.plusMinutes(request.getRequestedMinutes());
        request.setStatus("APPROVED");
        request.setApproverUserId(UserContext.userId());
        request.setApproverName(actorName());
        request.setApproveComment(trimToNull(comment));
        request.setApproveTime(now);
        request.setExpireAt(expireAt);
        requestMapper.updateById(request);

        SysResourceGrant grant = new SysResourceGrant();
        grant.setUserId(request.getRequesterUserId());
        grant.setPermission("RX_VIEW_SENSITIVE");
        grant.setResourceType(RESOURCE_OPTOMETRY);
        grant.setResourceId(request.getTargetId());
        grant.setStoreId(request.getStoreId());
        grant.setSourceRequestId(request.getId());
        grant.setValidFrom(now);
        grant.setExpireAt(expireAt);
        grant.setReason("支持工单 " + request.getTicketNo() + "：" + request.getReason());
        grant.setGrantedBy(actorName());
        grant.setStatus(1);
        grantMapper.insert(grant);

        audit(request, "ACCESS_APPROVE",
                "批准支持工单 " + request.getTicketNo() + "，有效至 " + expireAt);
        return request;
    }

    @Transactional(rollbackFor = Exception.class)
    public SensitiveAccessRequest reject(Long id, String comment) {
        SensitiveAccessRequest request = requirePending(id);
        if (request.getRequesterUserId().equals(UserContext.userId())) {
            throw new BizException(403, "不能审批自己提交的访问申请");
        }
        if (UserContext.storeId() == null || !UserContext.storeId().equals(request.getStoreId())) {
            throw new BizException(403, "只能审批本门店的敏感访问申请");
        }
        request.setStatus("REJECTED");
        request.setApproverUserId(UserContext.userId());
        request.setApproverName(actorName());
        request.setApproveComment(trimToNull(comment));
        request.setApproveTime(LocalDateTime.now());
        requestMapper.updateById(request);
        audit(request, "ACCESS_REJECT",
                "拒绝支持工单 " + request.getTicketNo() + "，说明：" + trimToNull(comment));
        return request;
    }

    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long id) {
        SensitiveAccessRequest request = requestMapper.selectById(id);
        if (request == null) {
            throw new BizException("访问申请不存在");
        }
        boolean requester = request.getRequesterUserId().equals(UserContext.userId());
        boolean storeManager = UserContext.storeId() != null
                && UserContext.storeId().equals(request.getStoreId());
        if (!requester && !storeManager) {
            throw new BizException(403, "无权撤销该访问申请");
        }
        request.setStatus("REVOKED");
        requestMapper.updateById(request);
        SysResourceGrant grant = grantMapper.selectOne(Wrappers.<SysResourceGrant>lambdaQuery()
                .eq(SysResourceGrant::getSourceRequestId, request.getId())
                .eq(SysResourceGrant::getStatus, 1)
                .last("limit 1"));
        if (grant != null) {
            grant.setStatus(0);
            grantMapper.updateById(grant);
        }
        audit(request, "ACCESS_REVOKE", "撤销支持工单 " + request.getTicketNo());
    }

    private SensitiveAccessRequest requirePending(Long id) {
        SensitiveAccessRequest request = requestMapper.selectById(id);
        if (request == null || !"PENDING".equals(request.getStatus())) {
            throw new BizException("访问申请不存在或已处理");
        }
        return request;
    }

    private void expireStale() {
        requestMapper.update(null, Wrappers.<SensitiveAccessRequest>lambdaUpdate()
                .eq(SensitiveAccessRequest::getStatus, "APPROVED")
                .le(SensitiveAccessRequest::getExpireAt, LocalDateTime.now())
                .set(SensitiveAccessRequest::getStatus, "EXPIRED"));
    }

    private void audit(SensitiveAccessRequest request, String action, String detail) {
        auditService.recordRequired(UserContext.userId(), actorName(), action,
                "申请 #" + request.getId() + "：" + detail);
    }

    private String actorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
