package com.mingliang.store.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.store.service.ReminderService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/store/reminders")
@RequiredArgsConstructor
public class ReminderController {

    private final ReminderService reminderService;

    @PostMapping("/run")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Map<String, Integer>> run() {
        return R.ok(reminderService.runNow());
    }
}
