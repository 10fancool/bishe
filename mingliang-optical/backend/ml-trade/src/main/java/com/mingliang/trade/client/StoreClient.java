package com.mingliang.trade.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;
import java.util.Map;

@FeignClient(name = "ml-store", contextId = "storeDirectoryClient", path = "/store")
public interface StoreClient {
    @GetMapping("/{id}")
    R<Map<String, Object>> detail(@PathVariable("id") Long id);

    @PostMapping("/display-names")
    R<Map<Long, String>> displayNames(@RequestBody List<Long> ids);
}
