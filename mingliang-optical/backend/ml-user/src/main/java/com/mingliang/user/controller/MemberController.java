package com.mingliang.user.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.context.UserContext;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.common.util.CsvUtils;
import com.mingliang.user.dto.MemberDTO;
import com.mingliang.user.entity.Member;
import com.mingliang.user.service.MemberService;
import com.mingliang.user.vo.MemberVO;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/user/member")
@RequiredArgsConstructor
public class MemberController {

    private final MemberService memberService;

    @GetMapping("/new-today")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Long> newToday() {
        return R.ok(memberService.countNewToday());
    }

    @GetMapping("/list")
    @RequireRole({OPTOMETRY, QC, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> list(@RequestParam(required = false) String keyword,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(memberService.page(keyword, page, size));
        }
        return R.ok(memberService.list(keyword).stream()
                .map(member -> MemberVO.of(member, true))
                .toList());
    }

    /** 导出当前查询条件下的会员（手机号按列表口径脱敏，最多 5000 行）。 */
    @GetMapping("/export")
    @RequireRole({OPTOMETRY, QC, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public void export(@RequestParam(required = false) String keyword,
                       HttpServletResponse response) {
        List<Member> rows = memberService.exportRows(keyword);
        List<List<String>> data = new ArrayList<>();
        for (Member member : rows) {
            MemberVO view = MemberVO.of(member, true);
            data.add(List.of(
                    String.valueOf(member.getId()),
                    view.name() == null ? "" : view.name(),
                    view.phone() == null ? "" : view.phone(),
                    view.level() == null ? "" : view.level(),
                    view.points() == null ? "0" : String.valueOf(view.points()),
                    view.storeId() == null ? "" : String.valueOf(view.storeId()),
                    timeText(member.getCreateTime())
            ));
        }
        String filename = "members-" + LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
        CsvUtils.write(response, filename,
                List.of("会员ID", "姓名", "手机号", "等级", "积分", "开卡门店", "开卡时间"),
                data);
    }

    private String timeText(LocalDateTime value) {
        return value == null ? "" : value.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    @PostMapping
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Member> create(@Valid @RequestBody MemberDTO dto) {
        return R.ok(memberService.create(dto));
    }

    @PutMapping("/{id}")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Member> update(@PathVariable Long id, @Valid @RequestBody MemberDTO dto) {
        return R.ok(memberService.update(id, dto));
    }

    @GetMapping("/{id}")
    public R<MemberVO> detail(@PathVariable Long id) {
        Member member = memberService.get(id);
        // 只有会员本人能看到完整手机号；员工/管理员查询一律脱敏。
        boolean self = UserContext.memberId() != null && UserContext.memberId().equals(id);
        return R.ok(MemberVO.of(member, !self));
    }

    @GetMapping("/{id}/points")
    public R<?> points(@PathVariable Long id,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(memberService.pointsPage(id, page, size));
        }
        return R.ok(memberService.points(id));
    }

    @PostMapping("/{id}/points/adjust")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Member> adjust(@PathVariable Long id,
                            @RequestParam Integer change,
                            @RequestParam(required = false) String reason) {
        return R.ok(memberService.adjustPoints(id, change, reason));
    }

    /** 交易服务下单时扣减积分。 */
    @PostMapping("/{id}/points/redeem")
    public R<Member> redeem(@PathVariable Long id,
                            @RequestParam Integer points,
                            @RequestParam String bizNo,
                            @RequestParam(required = false) String reason) {
        CurrentUserGuard.requireInternal();
        return R.ok(memberService.redeemPoints(id, points, bizNo, reason));
    }

    /** 支付完成后发放积分。 */
    @PostMapping("/{id}/points/earn")
    public R<Member> earn(@PathVariable Long id,
                          @RequestParam Integer points,
                          @RequestParam String bizNo,
                          @RequestParam(required = false) String reason) {
        CurrentUserGuard.requireInternal();
        return R.ok(memberService.earnPoints(id, points, bizNo, reason));
    }

    @PostMapping("/{id}/points/reverse")
    public R<Void> reverse(@PathVariable Long id, @RequestParam String originalBizNo,
                           @RequestParam String bizNo, @RequestParam String reason) {
        CurrentUserGuard.requireInternal();
        memberService.reversePoints(id, originalBizNo, bizNo, reason);
        return R.ok();
    }

    @PostMapping("/display-names")
    public R<Map<Long, String>> displayNames(@RequestBody List<Long> ids) {
        CurrentUserGuard.checkDisplayBatch(ids);
        return R.ok(memberService.displayNames(ids));
    }
}
