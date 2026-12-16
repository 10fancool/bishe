package com.mingliang.store.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

@FeignClient(name = "ml-user", contextId = "storeAuditClient", path = "/user")
public interface AuditClient {
    @PostMapping("/audit")
    R<Void> record(@RequestBody Map<String, Object> body);
}
