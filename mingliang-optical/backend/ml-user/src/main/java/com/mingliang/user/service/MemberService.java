package com.mingliang.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.user.dto.MemberDTO;
import com.mingliang.user.entity.Member;
import com.mingliang.user.entity.PointLog;
import com.mingliang.user.mapper.MemberMapper;
import com.mingliang.user.mapper.PointLogMapper;
import com.mingliang.user.vo.MemberVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class MemberService {

    private final MemberMapper memberMapper;
    private final PointLogMapper pointLogMapper;
    private final AuditService auditService;

    public long countNewToday() {
        Long store = CurrentUserGuard.resolveStore(null);
        LocalDate today = LocalDate.now();
        return memberMapper.selectCount(Wrappers.<Member>lambdaQuery()
                .eq(store != null, Member::getStoreId, store)
                .ge(Member::getCreateTime, today.atStartOfDay())
                .lt(Member::getCreateTime, today.plusDays(1).atStartOfDay()));
    }

    public List<Member> list(String keyword) {
        return memberMapper.selectList(baseQuery(keyword).orderByDesc(Member::getId));
    }

    /** 导出用：沿用列表数据范围，最多 5000 行。 */
    public List<Member> exportRows(String keyword) {
        return memberMapper.selectList(baseQuery(keyword)
                .orderByDesc(Member::getId)
                .last("limit 5000"));
    }

    /** 分页版：带 page 参数时使用，避免会员量大时一次性全量返回。 */
    public PageResult<MemberVO> page(String keyword, Integer page, Integer size) {
        Page<Member> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<Member> result = memberMapper.selectPage(p,
                baseQuery(keyword).orderByDesc(Member::getId));
        return PageResult.of(result.getTotal(), result.getRecords().stream()
                .map(member -> MemberVO.of(member, true))
                .toList());
    }

    private LambdaQueryWrapper<Member> baseQuery(String keyword) {
        boolean hasKeyword = keyword != null && !keyword.isBlank();
        var query = Wrappers.<Member>lambdaQuery();
        // 前台/店长最常见的检索方式是按手机号找会员（顾客只报手机号），
        // 因此关键词同时匹配姓名与手机号；只按姓名匹配会让「搜手机号」按钮形同虚设。
        if (hasKeyword) {
            query.and(w -> w.like(Member::getName, keyword).or().like(Member::getPhone, keyword));
        }

        if (CurrentUserGuard.isConsumer()) {
            query.eq(Member::getId, UserContext.memberId());
        } else {
            Long scopedStore = CurrentUserGuard.resolveStore(null);
            if (scopedStore != null) {
                // 线上自助注册的会员还没有开卡门店，本店员工也要能搜到并为其建档/开卡。
                query.and(w -> w.eq(Member::getStoreId, scopedStore)
                        .or().isNull(Member::getStoreId));
            }
        }
        return query;
    }

    @Transactional(rollbackFor = Exception.class)
    public Member create(MemberDTO dto) {
        Long storeId = dto.storeId() != null ? dto.storeId() : UserContext.storeId();
        if (storeId == null) {
            throw new BizException("请选择开卡门店");
        }
        CurrentUserGuard.checkStore(storeId);
        if (dto.phone() == null || dto.phone().isBlank()) {
            throw new BizException("手机号不能为空");
        }
        String phone = dto.phone().trim();
        long exists = memberMapper.selectCount(Wrappers.<Member>lambdaQuery()
                .eq(Member::getPhone, phone));
        if (exists > 0) {
            throw new BizException(409, "该手机号已有会员档案");
        }
        Member member = new Member();
        member.setPhone(phone);
        member.setName(dto.name().trim());
        member.setLevel(dto.level() == null || dto.level().isBlank() ? "普通" : dto.level().trim());
        member.setPoints(0);
        member.setStoreId(storeId);
        memberMapper.insert(member);
        auditService.record(UserContext.userId(), UserContext.username(), "MEMBER_CREATE",
                "新增会员 #" + member.getId() + " " + member.getName()
                        + "，手机号 " + phone + "，门店 " + storeId);
        return member;
    }

    @Transactional(rollbackFor = Exception.class)
    public Member update(Long id, MemberDTO dto) {
        Member member = requireMember(id);
        CurrentUserGuard.checkStore(member.getStoreId());
        Long storeId = dto.storeId() != null ? dto.storeId() : member.getStoreId();
        if (storeId == null) {
            throw new BizException("请选择开卡门店");
        }
        CurrentUserGuard.checkStore(storeId);
        if (dto.phone() != null && !dto.phone().isBlank()) {
            String phone = dto.phone().trim();
            long exists = memberMapper.selectCount(Wrappers.<Member>lambdaQuery()
                    .eq(Member::getPhone, phone)
                    .ne(Member::getId, id));
            if (exists > 0) {
                throw new BizException(409, "该手机号已被其他会员使用");
            }
            member.setPhone(phone);
        }
        member.setName(dto.name().trim());
        member.setLevel(dto.level() == null || dto.level().isBlank() ? "普通" : dto.level().trim());
        member.setStoreId(storeId);
        memberMapper.updateById(member);
        auditService.record(UserContext.userId(), UserContext.username(), "MEMBER_UPDATE",
                "编辑会员 #" + id + " " + member.getName() + "，门店 " + storeId);
        return member;
    }

    public Member get(Long id) {
        CurrentUserGuard.checkMember(id);
        Member member = memberMapper.selectById(id);
        if (member == null) {
            throw new BizException("会员不存在");
        }
        CurrentUserGuard.checkStore(member.getStoreId());
        return member;
    }

    public List<PointLog> points(Long memberId) {
        get(memberId);
        return pointLogMapper.selectList(Wrappers.<PointLog>lambdaQuery()
                .eq(PointLog::getMemberId, memberId)
                .orderByDesc(PointLog::getId));
    }

    /** 积分流水分页：流水会随时间无限增长，前端必须按页拉取。 */
    public PageResult<PointLog> pointsPage(Long memberId, Integer page, Integer size) {
        get(memberId);
        Page<PointLog> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<PointLog> result = pointLogMapper.selectPage(p,
                Wrappers.<PointLog>lambdaQuery()
                        .eq(PointLog::getMemberId, memberId)
                        .orderByDesc(PointLog::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    @Transactional(rollbackFor = Exception.class)
    public Member adjustPoints(Long memberId, Integer change, String reason) {
        if (change == null || change == 0) {
            throw new BizException("积分变动值不能为 0");
        }
        get(memberId);
        Member member = changePoints(memberId, change, reason, null);
        auditService.recordRequired(UserContext.userId(), UserContext.username(), "MEMBER_POINTS_ADJUST",
                "会员 #" + memberId + " 积分 " + (change > 0 ? "+" : "") + change
                        + "，原因：" + (reason == null || reason.isBlank() ? "未填写" : reason));
        return member;
    }

    @Transactional(rollbackFor = Exception.class)
    public Member redeemPoints(Long memberId, Integer points, String bizNo, String reason) {
        if (points == null || points <= 0) {
            throw new BizException("使用积分必须大于 0");
        }
        Member locked = lockBalance(memberId);
        if (logExists(memberId, bizNo)) return locked;
        try {
            return changePoints(memberId, -points,
                    reason == null || reason.isBlank() ? "下单抵扣" : reason, bizNo);
        } catch (DuplicateKeyException e) {
            // 并发重复请求：唯一键 uk_member_biz 挡住第二次写入，按「已处理」返回。
            return alreadyProcessed(memberId, bizNo);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public Member earnPoints(Long memberId, Integer points, String bizNo, String reason) {
        if (points == null || points <= 0) {
            return requireMember(memberId);
        }
        Member locked = lockBalance(memberId);
        if (logExists(memberId, bizNo)) return locked;
        try {
            return changePoints(memberId, points,
                    reason == null || reason.isBlank() ? "消费奖励" : reason, bizNo);
        } catch (DuplicateKeyException e) {
            // 并发重复请求：唯一键 uk_member_biz 挡住第二次返分，按「已处理」返回。
            return alreadyProcessed(memberId, bizNo);
        }
    }

    private Member alreadyProcessed(Long memberId, String bizNo) {
        log.info("积分流水已存在，按已处理返回: memberId={}, bizNo={}", memberId, bizNo);
        return requireMember(memberId);
    }

    private Member changePoints(Long memberId, Integer change, String reason, String bizNo) {
        Member member = lockBalance(memberId);
        int current = member.getPoints() == null ? 0 : member.getPoints();
        int balance = Math.addExact(current, change);
        if (balance < 0) {
            throw new BizException("积分不足，当前仅剩 " + current);
        }

        // 先写流水再改余额：并发下唯一键冲突会在改动余额之前抛出，
        // 这样捕获 DuplicateKeyException 时本事务没有留下任何副作用。
        PointLog log = new PointLog();
        log.setMemberId(memberId);
        log.setChangePoints(change);
        log.setBalance(balance);
        log.setReason(reason);
        log.setBizNo(normalizeBizNo(bizNo));
        log.setOperatorUserId(UserContext.userId());
        log.setOperatorName(UserContext.username());
        pointLogMapper.insert(log);

        // 余额在数据库里做原子加减，不再「先查后回写」：两个人同时给同一会员
        // 加/扣分时，后写的人不会用旧余额覆盖前一笔变动。
        // 影响 0 行说明扣减后为负，抛异常让事务回滚，流水不会留下。
        int updated = memberMapper.addPoints(memberId, change);
        if (updated == 0) {
            Member latest = requireMember(memberId);
            throw new BizException("积分不足，当前仅剩 "
                    + (latest.getPoints() == null ? 0 : latest.getPoints()));
        }

        member.setPoints(balance);
        return member;
    }

    private String normalizeBizNo(String bizNo) {
        return bizNo == null || bizNo.isBlank() ? null : bizNo;
    }

    private Member requireMember(Long memberId) {
        Member member = memberMapper.selectById(memberId);
        if (member == null) {
            throw new BizException("会员不存在");
        }
        return member;
    }

    private boolean logExists(Long memberId, String bizNo) {
        if (bizNo == null || bizNo.isBlank()) {
            return false;
        }
        Long count = pointLogMapper.selectCount(Wrappers.<PointLog>lambdaQuery()
                .eq(PointLog::getMemberId, memberId)
                .eq(PointLog::getBizNo, bizNo));
        return count != null && count > 0;
    }

    private Member lockBalance(Long memberId) {
        Member row = memberMapper.lock(memberId);
        if (row == null) throw new BizException(404, "会员不存在");
        return row;
    }

    /** 只反向冲销真实流水。下单响应超时时，用零额流水挡住仍在路上的迟到扣积分请求。 */
    @Transactional
    public void reversePoints(Long memberId, String originalBizNo, String bizNo, String reason) {
        Member member = lockBalance(memberId);
        if (logExists(memberId, bizNo)) return;
        PointLog original = pointLogMapper.selectOne(Wrappers.<PointLog>lambdaQuery()
                .eq(PointLog::getMemberId, memberId).eq(PointLog::getBizNo, originalBizNo));
        if (original == null) {
            if (originalBizNo.endsWith("-EARN")) {
                throw new BizException(409, "未找到消费奖励流水，待核对");
            }
            PointLog fence = new PointLog();
            fence.setMemberId(memberId);
            fence.setChangePoints(0);
            fence.setBalance(member.getPoints());
            fence.setBizNo(originalBizNo);
            fence.setReason("原订单未完成，已关闭本次积分抵扣");
            pointLogMapper.insert(fence);
        } else if (original.getChangePoints() != 0) {
            changePoints(memberId, Math.negateExact(original.getChangePoints()), reason, bizNo);
        }
    }

    public Map<Long, String> displayNames(List<Long> ids) {
        return memberMapper.selectList(baseQuery(null).select(Member::getId, Member::getName)
                .in(Member::getId, ids)).stream().filter(m -> m.getName() != null)
                .collect(java.util.stream.Collectors.toMap(Member::getId, Member::getName));
    }
}
