package com.mingliang.trade.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.trade.dto.CouponTemplateDTO;
import com.mingliang.trade.entity.CouponTemplate;
import com.mingliang.trade.service.CouponService;
import com.mingliang.trade.vo.MyCouponVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/trade/coupons")
@RequiredArgsConstructor
public class CouponController {

    private final CouponService couponService;

    @GetMapping("/templates")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<?> templates(@RequestParam(required = false) Integer page,
                          @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(couponService.templates(page, size));
        }
        return R.ok(couponService.templates());
    }

    @PostMapping("/templates")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<CouponTemplate> createTemplate(@Valid @RequestBody CouponTemplateDTO dto) {
        return R.ok(couponService.createTemplate(dto));
    }

    @PostMapping("/templates/{id}/status")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Void> toggleTemplate(@org.springframework.web.bind.annotation.PathVariable Long id,
                                  @RequestParam Integer value) {
        couponService.toggleTemplate(id, value);
        return R.ok();
    }

    @GetMapping("/available")
    @RequireRole({CONSUMER})
    public R<List<CouponTemplate>> available(@RequestParam Long memberId) {
        CurrentUserGuard.checkMember(memberId);
        return R.ok(couponService.available(memberId));
    }

    @PostMapping("/claim")
    @RequireRole({CONSUMER})
    public R<MyCouponVO> claim(@RequestParam Long memberId, @RequestParam Long templateId) {
        CurrentUserGuard.checkMember(memberId);
        return R.ok(couponService.claim(memberId, templateId));
    }

    @GetMapping("/my")
    @RequireRole({CONSUMER})
    public R<?> mine(@RequestParam Long memberId,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        CurrentUserGuard.checkMember(memberId);
        if (page != null) {
            return R.ok(couponService.pageMyCoupons(memberId, page, size));
        }
        return R.ok(couponService.myCoupons(memberId));
    }
}
