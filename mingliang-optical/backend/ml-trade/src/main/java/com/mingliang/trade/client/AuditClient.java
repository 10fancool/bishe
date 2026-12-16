package com.mingliang.trade.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

/**
 * 把业务操作上报到用户服务的审计表。
 * 日志失败不能影响主流程，调用方自行 try-catch。
 */
@FeignClient(name = "ml-user", contextId = "auditClient", path = "/user")
public interface AuditClient {

    @PostMapping("/audit")
    R<Void> record(@RequestBody Map<String, Object> body);
}
