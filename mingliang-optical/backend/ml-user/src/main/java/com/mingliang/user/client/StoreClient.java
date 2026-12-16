package com.mingliang.user.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Map;

/**
 * 用户服务查询验光单归属，用于敏感访问申请的目标校验。
 */
@FeignClient(name = "ml-store", path = "/store")
public interface StoreClient {

    @GetMapping("/optometry/{id}")
    R<Map<String, Object>> optometry(@PathVariable("id") Long id);
}
