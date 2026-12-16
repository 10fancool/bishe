package com.mingliang.agent.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

@FeignClient(name = "ml-store", path = "/store")
public interface StoreClient {

    @GetMapping("/public/stores")
    R<List<Map<String, Object>>> listStores();

    @GetMapping("/public/stores/{id}/optometrists")
    R<List<Map<String, Object>>> listOptometrists(@PathVariable("id") Long id);

    @GetMapping("/public/slots")
    R<List<Map<String, Object>>> listSlots(@RequestParam("optometristId") Long optometristId,
                                           @RequestParam("date") String date);

    @GetMapping("/public/availability")
    R<List<Map<String, Object>>> availability(@RequestParam("date") String date);

    /** 指定验光单（服务端会按当前登录会员校验归属） */
    @GetMapping("/optometry/{id}")
    R<Map<String, Object>> optometry(@PathVariable("id") Long id);

    /** 当前登录会员最近一次验光单，避免让顾客报内部编号 */
    @GetMapping("/optometry/mine/latest")
    R<Map<String, Object>> latestOptometry();

    /** 指定期间内由智能顾问确认提交的预约数量（内部接口）。 */
    @GetMapping("/appointments/agent-conversions")
    R<Long> agentConversions(@RequestParam("dateFrom") String dateFrom,
                             @RequestParam("dateTo") String dateTo);
}
