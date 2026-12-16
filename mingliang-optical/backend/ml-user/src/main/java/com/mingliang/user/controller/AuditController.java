package com.mingliang.user.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.common.util.CsvUtils;
import com.mingliang.user.entity.AuditLog;
import com.mingliang.user.service.AuditService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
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
@RequestMapping("/user/audit")
@RequiredArgsConstructor
public class AuditController {

    private final AuditService auditService;

    /** 供其他服务内部调用，记录业务操作；required=true 表示关键审计，失败必须让调用方回滚。 */
    @PostMapping
    public R<Void> record(@RequestBody Map<String, Object> body) {
        CurrentUserGuard.requireInternal();
        Long userId = body.get("userId") == null ? null : Long.valueOf(String.valueOf(body.get("userId")));
        String username = (String) body.get("username");
        String action = (String) body.get("action");
        String detail = (String) body.get("detail");
        String ip = (String) body.get("ip");
        String traceId = (String) body.get("traceId");
        if (Boolean.TRUE.equals(body.get("required"))) {
            auditService.recordRequired(userId, username, action, detail, ip, traceId);
        } else {
            auditService.record(userId, username, action, detail, ip, traceId);
        }
        return R.ok();
    }

    @GetMapping("/list")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<?> list(@RequestParam(required = false) String action,
                     @RequestParam(required = false) Integer limit,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(auditService.page(action, page, size));
        }
        return R.ok(auditService.list(action, limit));
    }

    /** 导出审计日志（最多 5000 行，可按动作过滤）。 */
    @GetMapping("/export")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public void export(@RequestParam(required = false) String action,
                       HttpServletResponse response) {
        List<AuditLog> rows = auditService.exportRows(action);
        List<List<String>> data = new ArrayList<>();
        for (AuditLog log : rows) {
            data.add(List.of(
                    String.valueOf(log.getId()),
                    timeText(log.getCreateTime()),
                    nvl(log.getUsername()),
                    nvl(log.getAction()),
                    nvl(log.getStoreId()),
                    nvl(log.getRoleCode()),
                    nvl(log.getResult()),
                    nvl(log.getDetail()),
                    nvl(log.getIp()),
                    nvl(log.getTraceId())
            ));
        }
        String filename = "audit-" + LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
        CsvUtils.write(response, filename,
                List.of("ID", "时间", "操作人", "动作", "门店ID", "角色", "结果", "详情", "IP", "traceId"),
                data);
    }

    private String nvl(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String timeText(LocalDateTime value) {
        return value == null ? "" : value.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
