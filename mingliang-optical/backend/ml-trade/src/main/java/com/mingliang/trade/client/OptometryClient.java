package com.mingliang.trade.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;
import java.util.Map;

/**
 * 下单时校验处方归属，需要读门店服务的验光单。
 */
@FeignClient(name = "ml-store", path = "/store")
public interface OptometryClient {

    @GetMapping("/optometry/{id}")
    R<Map<String, Object>> detail(@PathVariable("id") Long id);

    @PostMapping("/optometry/display-names")
    R<Map<Long, String>> displayNames(@RequestBody List<Long> ids);
}
