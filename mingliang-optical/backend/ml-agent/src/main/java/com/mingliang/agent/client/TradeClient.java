package com.mingliang.agent.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

@FeignClient(name = "ml-trade", path = "/trade")
public interface TradeClient {

    @GetMapping("/orders")
    R<List<Map<String, Object>>> listOrders(@RequestParam("memberId") Long memberId);

    @GetMapping("/orders/{orderNo}")
    R<Map<String, Object>> orderDetail(@PathVariable("orderNo") String orderNo);

    /** 镜片选型计算：由交易服务用确定性公式算出，模型只拿结论 */
    @PostMapping("/lens/advise")
    R<Map<String, Object>> lensAdvise(@RequestBody Map<String, Object> body);

    /** 商品公开详情：镜架材质、框型、尺寸与在售 SKU */
    @GetMapping("/public/products/{spuId}")
    R<Map<String, Object>> product(@PathVariable("spuId") Long spuId,
                                   @RequestParam(value = "storeId", required = false) Long storeId);
}
