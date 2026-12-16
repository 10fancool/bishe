package com.mingliang.trade.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.trade.dto.NotifyPreferenceDTO;
import com.mingliang.trade.dto.NotifyPushDTO;
import com.mingliang.trade.dto.StaffNotifyPushDTO;
import com.mingliang.trade.entity.NotifyMessage;
import com.mingliang.trade.entity.NotifyPreference;
import com.mingliang.trade.service.NotifyService;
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
@RequestMapping("/trade/notify")
@RequiredArgsConstructor
public class NotifyController {

    private final NotifyService notifyService;

    @GetMapping("/list")
    @RequireRole({CONSUMER})
    public R<?> list(@RequestParam Long memberId,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        CurrentUserGuard.checkMember(memberId);
        if (page != null) {
            return R.ok(notifyService.page(memberId, page, size));
        }
        return R.ok(notifyService.list(memberId));
    }

    @GetMapping("/unread")
    @RequireRole({CONSUMER})
    public R<Long> unread(@RequestParam Long memberId) {
        CurrentUserGuard.checkMember(memberId);
        return R.ok(notifyService.unread(memberId));
    }

    @PostMapping("/read")
    @RequireRole({CONSUMER})
    public R<Void> read(@RequestParam Long memberId) {
        CurrentUserGuard.checkMember(memberId);
        notifyService.markRead(memberId);
        return R.ok();
    }

    @PostMapping("/read-one")
    @RequireRole({CONSUMER})
    public R<Void> readOne(@RequestParam Long memberId, @RequestParam Long id) {
        CurrentUserGuard.checkMember(memberId);
        notifyService.markRead(memberId, id);
        return R.ok();
    }

    @GetMapping("/preferences")
    @RequireRole({CONSUMER})
    public R<NotifyPreference> preferences(@RequestParam Long memberId) {
        CurrentUserGuard.checkMember(memberId);
        return R.ok(notifyService.preferences(memberId));
    }

    @PostMapping("/preferences")
    @RequireRole({CONSUMER})
    public R<NotifyPreference> savePreferences(@RequestParam Long memberId,
                                               @Valid @RequestBody NotifyPreferenceDTO dto) {
        CurrentUserGuard.checkMember(memberId);
        return R.ok(notifyService.savePreferences(memberId, dto));
    }

    @GetMapping("/staff/list")
    @RequireRole({SALES, OPTOMETRY, LAB, QC, STORE_MGR, ORDER_AUDIT, HQ_OPS, SYS_ADMIN})
    public R<?> staffList(@RequestParam(required = false) Integer page,
                          @RequestParam(required = false) Integer size) {
        return R.ok(notifyService.staffPage(page, size));
    }

    @GetMapping("/staff/unread")
    @RequireRole({SALES, OPTOMETRY, LAB, QC, STORE_MGR, ORDER_AUDIT, HQ_OPS, SYS_ADMIN})
    public R<Long> staffUnread() {
        return R.ok(notifyService.staffUnread());
    }

    @PostMapping("/staff/read")
    @RequireRole({SALES, OPTOMETRY, LAB, QC, STORE_MGR, ORDER_AUDIT, HQ_OPS, SYS_ADMIN})
    public R<Void> staffReadAll() {
        notifyService.staffMarkRead();
        return R.ok();
    }

    @PostMapping("/staff/read-one")
    @RequireRole({SALES, OPTOMETRY, LAB, QC, STORE_MGR, ORDER_AUDIT, HQ_OPS, SYS_ADMIN})
    public R<Void> staffReadOne(@RequestParam Long id) {
        notifyService.staffMarkRead(id);
        return R.ok();
    }

    @PostMapping("/internal/push")
    public R<Void> internalPush(@Valid @RequestBody NotifyPushDTO dto) {
        CurrentUserGuard.requireInternal();
        notifyService.push(dto.memberId(), dto.title(), dto.content(), dto.type(), dto.bizNo());
        return R.ok();
    }

    @PostMapping("/internal/staff-push")
    public R<Void> internalStaffPush(@RequestBody StaffNotifyPushDTO dto) {
        CurrentUserGuard.requireInternal();
        notifyService.pushStaff(dto.storeId(), dto.roleCodes(), dto.title(),
                dto.content(), dto.type(), dto.bizNo());
        return R.ok();
    }

    @PostMapping("/retry")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Integer> retry() {
        return R.ok(notifyService.retryPending());
    }
}
