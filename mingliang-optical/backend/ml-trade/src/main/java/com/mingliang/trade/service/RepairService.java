package com.mingliang.trade.service;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.trade.client.MemberScopeGuard;
import com.mingliang.trade.dto.RepairCreateDTO;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.entity.RepairOrder;
import com.mingliang.trade.mapper.OrderMainMapper;
import com.mingliang.trade.mapper.RepairOrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class RepairService {

    private final RepairOrderMapper repairOrderMapper;
    private final OrderMainMapper orderMainMapper;
    private final NotifyService notifyService;
    private final AuditReporter auditReporter;
    private final MemberScopeGuard memberScopeGuard;

    @Transactional(rollbackFor = Exception.class)
    public RepairOrder create(RepairCreateDTO dto) {
        Long memberId = resolveMember(dto);
        CurrentUserGuard.checkMember(memberId);
        CurrentUserGuard.checkStore(dto.storeId());
        // 员工代客：会员必须归本店或尚未开卡；顾客本人不受此限
        memberScopeGuard.checkServiceable(memberId, dto.storeId());

        if (dto.requestId() != null && !dto.requestId().isBlank()) {
            RepairOrder existing = repairOrderMapper.selectOne(
                    Wrappers.<RepairOrder>lambdaQuery()
                            .eq(RepairOrder::getRequestId, dto.requestId())
                            .last("limit 1"));
            if (existing != null) {
                if (!memberId.equals(existing.getMemberId())) {
                    throw new BizException(409, "请求号已被其他调修工单使用");
                }
                return existing;
            }
        }

        if (dto.orderNo() != null && !dto.orderNo().isBlank()) {
            OrderMain linked = orderMainMapper.selectOne(Wrappers.<OrderMain>lambdaQuery()
                    .eq(OrderMain::getOrderNo, dto.orderNo())
                    .last("limit 1"));
            if (linked == null || !memberId.equals(linked.getMemberId())) {
                throw new BizException(403, "关联订单不属于当前会员");
            }
            if (!dto.storeId().equals(linked.getStoreId())) {
                throw new BizException("调修门店必须与关联订单门店一致");
            }
        }

        RepairOrder order = new RepairOrder();
        order.setRepairNo(generateNo());
        order.setMemberId(memberId);
        order.setStoreId(dto.storeId());
        order.setOrderNo(blankToNull(dto.orderNo()));
        order.setType(dto.type().trim());
        order.setDescription(dto.description().trim());
        order.setStatus("PENDING");
        order.setOperatorUserId(UserContext.userId());
        order.setOperatorName(operatorName());
        order.setDelegationReason(CurrentUserGuard.isConsumer()
                ? "会员本人提交" : requiredDelegationReason(dto.delegationReason()));
        order.setRequestId(dto.requestId());
        repairOrderMapper.insert(order);
        notifyService.push(memberId, "调修工单已提交",
                "工单 " + order.getRepairNo() + " 已进入门店受理队列，可在调修服务中查看处理进度。",
                "REPAIR", order.getRepairNo());
        auditReporter.report("REPAIR_CREATE",
                "调修工单 " + order.getRepairNo() + "，会员 " + memberId
                        + "，门店 " + order.getStoreId() + "，类型 " + order.getType());
        return order;
    }

    public List<RepairOrder> list(String status, Long storeId, Long memberId) {
        Long scopedStore = storeId;
        Long scopedMember = memberId;
        if (CurrentUserGuard.isConsumer()) {
            scopedMember = requireConsumerMember();
            if (memberId != null && !scopedMember.equals(memberId)) {
                throw new BizException(403, "无权查看他人的调修工单");
            }
            scopedStore = null;
        } else {
            CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);
            scopedStore = CurrentUserGuard.resolveStore(storeId);
        }
        return repairOrderMapper.selectList(Wrappers.<RepairOrder>lambdaQuery()
                .eq(status != null && !status.isBlank(), RepairOrder::getStatus, status)
                .eq(scopedStore != null, RepairOrder::getStoreId, scopedStore)
                .eq(scopedMember != null, RepairOrder::getMemberId, scopedMember)
                .orderByDesc(RepairOrder::getId));
    }

    /** 分页版调修列表：工单会持续增长，后台按页拉取。 */
    public PageResult<RepairOrder> page(String status, Long storeId, Long memberId,
                                        Integer page, Integer size) {
        Long scopedStore = storeId;
        Long scopedMember = memberId;
        if (CurrentUserGuard.isConsumer()) {
            scopedMember = requireConsumerMember();
            if (memberId != null && !scopedMember.equals(memberId)) {
                throw new BizException(403, "无权查看他人的调修工单");
            }
            scopedStore = null;
        } else {
            CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);
            scopedStore = CurrentUserGuard.resolveStore(storeId);
        }
        Page<RepairOrder> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<RepairOrder> result = repairOrderMapper.selectPage(p,
                Wrappers.<RepairOrder>lambdaQuery()
                        .eq(status != null && !status.isBlank(), RepairOrder::getStatus, status)
                        .eq(scopedStore != null, RepairOrder::getStoreId, scopedStore)
                        .eq(scopedMember != null, RepairOrder::getMemberId, scopedMember)
                        .orderByDesc(RepairOrder::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    @Transactional(rollbackFor = Exception.class)
    public RepairOrder handle(Long id, String status, String handler, String reply) {
        CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);
        RepairOrder order = repairOrderMapper.selectById(id);
        if (order == null) {
            throw new BizException("工单不存在");
        }
        CurrentUserGuard.checkStore(order.getStoreId());
        if (!isAllowedTransition(order.getStatus(), status)) {
            throw new BizException("不允许的调修状态流转：" + order.getStatus() + " → " + status);
        }
        String oldStatus = order.getStatus();
        order.setStatus(status);
        // 处理人取当前登录账号，不能采用前端传入的 handler，避免伪造经办人。
        order.setHandler(operatorName());
        order.setReply(reply);
        if ("DONE".equals(status) || "REJECTED".equals(status)) {
            order.setFinishTime(LocalDateTime.now());
        }
        repairOrderMapper.updateById(order);
        if (!status.equals(oldStatus)) {
            String title = "DONE".equals(status) ? "调修已完成"
                    : "REJECTED".equals(status) ? "调修工单未受理" : "调修处理中";
            notifyService.push(order.getMemberId(), title,
                    "工单 " + order.getRepairNo() + " 状态已更新为 " + status
                            + (reply == null || reply.isBlank() ? "。" : "：" + reply),
                    "REPAIR", order.getRepairNo() + ":" + status);
        }
        auditReporter.report("REPAIR_HANDLE",
                "调修工单 " + order.getRepairNo() + " " + oldStatus + " → " + status
                        + (reply == null || reply.isBlank() ? "" : "，说明：" + reply));
        return order;
    }

    private String generateNo() {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        return "RP" + date + ThreadLocalRandom.current().nextInt(100000, 999999);
    }

    private Long resolveMember(RepairCreateDTO dto) {
        if (CurrentUserGuard.isConsumer()) {
            Long mine = requireConsumerMember();
            if (dto.memberId() != null && !mine.equals(dto.memberId())) {
                throw new BizException(403, "不能为其他会员提交调修");
            }
            return mine;
        }
        CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);
        if (dto.memberId() == null) {
            throw new BizException("员工代客提交调修时必须选择会员");
        }
        return dto.memberId();
    }

    private Long requireConsumerMember() {
        Long memberId = UserContext.memberId();
        if (memberId == null) {
            throw new BizException(403, "当前账号未绑定会员档案");
        }
        return memberId;
    }

    private String requiredDelegationReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BizException("员工代客提交调修必须填写委托依据");
        }
        return reason.trim();
    }

    private boolean isAllowedTransition(String from, String to) {
        if ("PENDING".equals(from)) {
            return "PROCESSING".equals(to) || "DONE".equals(to) || "REJECTED".equals(to);
        }
        if ("PROCESSING".equals(from)) {
            return "DONE".equals(to) || "REJECTED".equals(to);
        }
        return false;
    }

    private String operatorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
