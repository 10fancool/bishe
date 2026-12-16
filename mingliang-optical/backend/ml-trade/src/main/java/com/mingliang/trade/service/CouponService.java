package com.mingliang.trade.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.trade.dto.CouponTemplateDTO;
import com.mingliang.trade.entity.CouponTemplate;
import com.mingliang.trade.entity.MemberCoupon;
import com.mingliang.trade.mapper.CouponTemplateMapper;
import com.mingliang.trade.mapper.MemberCouponMapper;
import com.mingliang.trade.vo.MyCouponVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CouponService {

    private final CouponTemplateMapper templateMapper;
    private final MemberCouponMapper memberCouponMapper;
    private final AuditReporter auditReporter;

    public List<CouponTemplate> templates() {
        return templateMapper.selectList(Wrappers.<CouponTemplate>lambdaQuery()
                .orderByDesc(CouponTemplate::getId));
    }

    /** 分页版模板列表。 */
    public PageResult<CouponTemplate> templates(Integer page, Integer size) {
        Page<CouponTemplate> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<CouponTemplate> result = templateMapper.selectPage(p,
                Wrappers.<CouponTemplate>lambdaQuery().orderByDesc(CouponTemplate::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    public List<CouponTemplate> available(Long memberId) {
        return templateMapper.available(memberId);
    }

    @Transactional(rollbackFor = Exception.class)
    public MyCouponVO claim(Long memberId, Long templateId) {
        // Serialize the per-member count and global issuance check for this template.
        CouponTemplate template = templateMapper.lock(templateId);
        LocalDateTime now = LocalDateTime.now();
        if (template == null || template.getStatus() != 1
                || template.getValidFrom().isAfter(now)
                || !template.getValidTo().isAfter(now)) {
            throw new BizException("优惠券活动不存在或已结束");
        }
        if (countMemberClaims(memberId, templateId) >= template.getPerMemberLimit()) {
            throw new BizException("该活动每人最多领取 " + template.getPerMemberLimit() + " 张");
        }
        if (templateMapper.incrementIssued(templateId) == 0) {
            throw new BizException("优惠券已领完");
        }

        MemberCoupon coupon = new MemberCoupon();
        coupon.setCouponNo(generateNo());
        coupon.setTemplateId(templateId);
        coupon.setMemberId(memberId);
        coupon.setStatus("UNUSED");
        coupon.setReceiveTime(now);
        coupon.setExpireAt(template.getValidTo());
        memberCouponMapper.insert(coupon);
        return MyCouponVO.of(coupon, template);
    }

    public List<MyCouponVO> myCoupons(Long memberId) {
        memberCouponMapper.update(null, Wrappers.<MemberCoupon>lambdaUpdate()
                .eq(MemberCoupon::getMemberId, memberId)
                .eq(MemberCoupon::getStatus, "UNUSED")
                .le(MemberCoupon::getExpireAt, LocalDateTime.now())
                .set(MemberCoupon::getStatus, "EXPIRED"));
        List<MemberCoupon> coupons = memberCouponMapper.selectList(
                Wrappers.<MemberCoupon>lambdaQuery()
                        .eq(MemberCoupon::getMemberId, memberId)
                        .orderByAsc(MemberCoupon::getStatus)
                        .orderByDesc(MemberCoupon::getId));
        if (coupons.isEmpty()) {
            return List.of();
        }
        Map<Long, CouponTemplate> templates = templateMapper.selectList(
                        Wrappers.<CouponTemplate>lambdaQuery()
                                .in(CouponTemplate::getId,
                                        coupons.stream().map(MemberCoupon::getTemplateId).distinct().toList()))
                .stream().collect(Collectors.toMap(CouponTemplate::getId, Function.identity()));
        return coupons.stream()
                .map(coupon -> MyCouponVO.of(coupon, templates.get(coupon.getTemplateId())))
                .toList();
    }

    /** 分页版我的优惠券：持券会随活动累积。 */
    public PageResult<MyCouponVO> pageMyCoupons(Long memberId, Integer page, Integer size) {
        memberCouponMapper.update(null, Wrappers.<MemberCoupon>lambdaUpdate()
                .eq(MemberCoupon::getMemberId, memberId)
                .eq(MemberCoupon::getStatus, "UNUSED")
                .le(MemberCoupon::getExpireAt, LocalDateTime.now())
                .set(MemberCoupon::getStatus, "EXPIRED"));
        Page<MemberCoupon> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<MemberCoupon> result = memberCouponMapper.selectPage(p,
                Wrappers.<MemberCoupon>lambdaQuery()
                        .eq(MemberCoupon::getMemberId, memberId)
                        .orderByAsc(MemberCoupon::getStatus)
                        .orderByDesc(MemberCoupon::getId));
        List<MemberCoupon> coupons = result.getRecords();
        if (coupons.isEmpty()) {
            return PageResult.of(result.getTotal(), List.of());
        }
        Map<Long, CouponTemplate> templates = templateMapper.selectList(
                        Wrappers.<CouponTemplate>lambdaQuery()
                                .in(CouponTemplate::getId,
                                        coupons.stream().map(MemberCoupon::getTemplateId).distinct().toList()))
                .stream().collect(Collectors.toMap(CouponTemplate::getId, Function.identity()));
        return PageResult.of(result.getTotal(), coupons.stream()
                .map(coupon -> MyCouponVO.of(coupon, templates.get(coupon.getTemplateId())))
                .toList());
    }

    @Transactional(rollbackFor = Exception.class)
    public CouponUseResult useCoupon(Long memberId, Long memberCouponId,
                                     String orderNo, BigDecimal orderAmount) {
        BigDecimal discount = previewDiscount(memberId, memberCouponId, orderAmount);
        if (memberCouponMapper.use(memberCouponId, memberId, orderNo) == 0) {
            throw new BizException(409, "优惠券状态已变化，请重新选择");
        }
        return new CouponUseResult(memberCouponId, discount);
    }

    public BigDecimal previewDiscount(Long memberId, Long memberCouponId,
                                      BigDecimal orderAmount) {
        if (memberCouponId == null) {
            return BigDecimal.ZERO;
        }
        MemberCoupon coupon = memberCouponMapper.selectById(memberCouponId);
        if (coupon == null || !memberId.equals(coupon.getMemberId())) {
            throw new BizException(403, "优惠券不属于当前会员");
        }
        if (!"UNUSED".equals(coupon.getStatus()) || !coupon.getExpireAt().isAfter(LocalDateTime.now())) {
            throw new BizException("优惠券已使用或已过期");
        }
        CouponTemplate template = templateMapper.selectById(coupon.getTemplateId());
        if (template == null) {
            throw new BizException("优惠券活动不存在");
        }
        if (orderAmount.compareTo(template.getThresholdAmount()) < 0) {
            throw new BizException("订单未达到优惠券使用门槛 " + template.getThresholdAmount() + " 元");
        }
        return calculateDiscount(template, orderAmount);
    }

    public void restoreCoupon(Long memberCouponId, Long memberId, String orderNo) {
        if (memberCouponId != null) {
            memberCouponMapper.restore(memberCouponId, memberId, orderNo);
        }
    }

    public CouponTemplate createTemplate(CouponTemplateDTO dto) {
        String type = dto.type().trim().toUpperCase();
        if (!"FIXED".equals(type) && !"PERCENT".equals(type)) {
            throw new BizException("优惠券类型仅支持 FIXED 或 PERCENT");
        }
        if (!dto.validTo().isAfter(dto.validFrom())) {
            throw new BizException("结束时间必须晚于开始时间");
        }
        if ("PERCENT".equals(type)
                && dto.discountValue().compareTo(BigDecimal.ONE) > 0) {
            throw new BizException("比例券折扣值应使用 0.01～1 之间的小数，例如 0.10 表示九折");
        }
        CouponTemplate template = new CouponTemplate();
        template.setCode("CP" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + ThreadLocalRandom.current().nextInt(100, 999));
        template.setName(dto.name().trim());
        template.setType(type);
        template.setThresholdAmount(dto.thresholdAmount());
        template.setDiscountValue(dto.discountValue());
        template.setMaxDiscount(dto.maxDiscount());
        template.setValidFrom(dto.validFrom());
        template.setValidTo(dto.validTo());
        template.setTotalCount(dto.totalCount());
        template.setIssuedCount(0);
        template.setPerMemberLimit(dto.perMemberLimit());
        template.setStatus(1);
        template.setCreateBy(operatorName());
        templateMapper.insert(template);
        auditReporter.report("COUPON_TEMPLATE_CREATE",
                "新建优惠券模板 #" + template.getId() + " " + template.getName()
                        + "，总量 " + template.getTotalCount());
        return template;
    }

    public void toggleTemplate(Long id, Integer status) {
        CouponTemplate template = templateMapper.selectById(id);
        if (template == null) {
            throw new BizException("优惠券活动不存在");
        }
        template.setStatus(status);
        templateMapper.updateById(template);
        auditReporter.report("COUPON_TEMPLATE_STATUS",
                "优惠券模板 #" + id + " " + template.getName() + " 状态改为 " + status);
    }

    private long countMemberClaims(Long memberId, Long templateId) {
        return memberCouponMapper.selectCount(Wrappers.<MemberCoupon>lambdaQuery()
                .eq(MemberCoupon::getMemberId, memberId)
                .eq(MemberCoupon::getTemplateId, templateId));
    }

    private BigDecimal calculateDiscount(CouponTemplate template, BigDecimal amount) {
        BigDecimal discount = "PERCENT".equals(template.getType())
                ? amount.multiply(template.getDiscountValue())
                : template.getDiscountValue();
        if (template.getMaxDiscount() != null) {
            discount = discount.min(template.getMaxDiscount());
        }
        return discount.min(amount).setScale(2, RoundingMode.DOWN);
    }

    private String generateNo() {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        return "MC" + date + ThreadLocalRandom.current().nextInt(100000, 999999);
    }

    private String operatorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }

    public record CouponUseResult(Long couponId, BigDecimal discount) {
    }
}
