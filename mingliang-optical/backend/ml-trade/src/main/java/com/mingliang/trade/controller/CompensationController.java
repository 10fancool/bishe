package com.mingliang.trade.controller;

import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.trade.service.AuditReporter;
import com.mingliang.trade.service.CompensationQueue;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import static com.mingliang.common.security.RoleCode.HQ_OPS;
import static com.mingliang.common.security.RoleCode.SYS_ADMIN;

@RestController
@RequestMapping("/trade/compensations")
@RequiredArgsConstructor
public class CompensationController {
    private final CompensationQueue queue;
    private final AuditReporter audit;

    @GetMapping
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<?> open(@RequestParam(defaultValue = "0") long afterId) {
        return R.ok(queue.openTasks(afterId));
    }

    @PostMapping("/{id}/retry")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    @Transactional
    public R<Void> retry(@PathVariable long id) {
        queue.requeue(id);
        audit.reportRequired("COMPENSATION_RETRY", "人工重试任务 " + id);
        return R.ok();
    }
}
