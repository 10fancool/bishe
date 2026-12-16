package com.mingliang.store.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.store.dto.OptometryDTO;
import com.mingliang.store.entity.OptometryRecord;
import com.mingliang.store.service.OptometryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/store/optometry")
@RequiredArgsConstructor
public class OptometryController {

    private final OptometryService optometryService;

    @PostMapping
    @RequireRole({OPTOMETRY, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<OptometryRecord> create(@Valid @RequestBody OptometryDTO dto) {
        return R.ok(optometryService.create(dto));
    }

    @PostMapping("/drafts")
    @RequireRole({OPTOMETRY, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<OptometryRecord> saveDraft(@Valid @RequestBody OptometryDTO dto) {
        return R.ok(optometryService.saveDraft(dto));
    }

    @GetMapping("/drafts/mine")
    @RequireRole({OPTOMETRY, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<OptometryRecord>> myDrafts() {
        return R.ok(optometryService.myDrafts());
    }

    @PostMapping("/drafts/{id}/submit")
    @RequireRole({OPTOMETRY, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<OptometryRecord> submitDraft(@PathVariable Long id,
                                          @RequestParam Integer version) {
        return R.ok(optometryService.submitDraft(id, version));
    }

    @DeleteMapping("/drafts/{id}")
    @RequireRole({OPTOMETRY, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> discardDraft(@PathVariable Long id) {
        optometryService.discardDraft(id);
        return R.ok();
    }

    /** 顾客生成跨店处方调阅码，30 分钟内有效。 */
    @PostMapping("/{id}/share")
    @RequireRole(CONSUMER)
    public R<Map<String, Object>> createShareGrant(@PathVariable Long id) {
        return R.ok(optometryService.createShareGrant(id));
    }

    /** 他店员工凭码只读调阅处方，可用于本店订单绑定。 */
    @PostMapping("/share/redeem")
    public R<OptometryRecord> redeemShareGrant(@RequestParam String code,
                                               @RequestParam(required = false) Long storeId) {
        return R.ok(optometryService.redeemShareGrant(code, storeId));
    }

    @GetMapping("/{id}")
    public R<OptometryRecord> detail(@PathVariable Long id) {
        return R.ok(optometryService.getById(id));
    }

    /** 当前会员历次验光记录，供屈光趋势图使用。 */
    @GetMapping("/mine")
    @RequireRole(CONSUMER)
    public R<List<OptometryRecord>> mine() {
        return R.ok(optometryService.listByMember(com.mingliang.common.context.UserContext.memberId()));
    }

    /** 当前登录会员最近一次验光单：顾客不需要知道内部编号 */
    @GetMapping("/mine/latest")
    public R<OptometryRecord> latestMine() {
        return R.ok(optometryService.latestForCurrentMember());
    }

    @GetMapping("/member/{memberId}")
    public R<?> listByMember(@PathVariable Long memberId,
                             @RequestParam(required = false) Integer page,
                             @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(optometryService.pageByMember(memberId, page, size));
        }
        return R.ok(optometryService.listByMember(memberId));
    }

    /** 待复核的高风险处方 */
    @GetMapping("/review/pending")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> pendingReview(@RequestParam(required = false) Integer page,
                              @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(optometryService.pagePendingReview(page, size));
        }
        return R.ok(optometryService.pendingReview());
    }

    /** 历史处方更正：新增版本，不覆盖原始记录。 */
    @PostMapping("/{id}/correct")
    @RequireRole({OPTOMETRY, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<OptometryRecord> correct(@PathVariable Long id,
                                      @Valid @RequestBody OptometryDTO dto,
                                      @RequestParam String reason) {
        return R.ok(optometryService.correct(id, dto, reason));
    }

    /** 店长复核处方 */
    @PostMapping("/{id}/review")
    public R<OptometryRecord> review(@PathVariable Long id,
                                     @RequestParam boolean pass,
                                     @RequestParam(required = false) String remark) {
        return R.ok(optometryService.review(id, pass, remark));
    }

    @PostMapping("/display-names")
    public R<Map<Long, String>> displayNames(@RequestBody List<Long> ids) {
        CurrentUserGuard.checkDisplayBatch(ids);
        return R.ok(optometryService.displayNumbers(ids));
    }
}
