package com.mingliang.trade.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

@FeignClient(name = "ml-user", contextId = "memberClient", path = "/user/member")
public interface MemberClient {

    @GetMapping("/{id}")
    R<Map<String, Object>> detail(@PathVariable("id") Long id);

    @PostMapping("/{id}/points/redeem")
    R<Map<String, Object>> redeem(@PathVariable("id") Long id,
                                  @RequestParam Integer points,
                                  @RequestParam String bizNo,
                                  @RequestParam(required = false) String reason);

    @PostMapping("/{id}/points/earn")
    R<Map<String, Object>> earn(@PathVariable("id") Long id,
                                @RequestParam Integer points,
                                @RequestParam String bizNo,
                                @RequestParam(required = false) String reason);

    @PostMapping("/{id}/points/reverse")
    R<Void> reverse(@PathVariable("id") Long id, @RequestParam String originalBizNo,
                    @RequestParam String bizNo, @RequestParam String reason);

    @PostMapping("/display-names")
    R<Map<Long, String>> displayNames(@RequestBody List<Long> ids);
}
