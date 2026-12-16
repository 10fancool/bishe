package com.mingliang.agent.tool;

import com.mingliang.agent.client.StoreClient;
import com.mingliang.agent.client.TradeClient;
import com.mingliang.common.result.R;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 智能体工具的关键约束测试。
 * 重点不是"能不能返回"，而是"有没有把不该给模型的东西给出去"。
 */
class AgentToolPrivacyTest {

    private Map<String, Object> prescription() {
        Map<String, Object> rx = new LinkedHashMap<>();
        rx.put("odSph", -5.25);
        rx.put("odCyl", -2.75);
        rx.put("osSph", -5.00);
        rx.put("osCyl", -2.50);
        rx.put("odAdd", 1.50);
        rx.put("examDate", "2026-11-19");
        rx.put("validUntil", java.time.LocalDate.now().plusYears(1).toString());
        rx.put("reviewStatus", "APPROVED");
        rx.put("pd", 64.0);
        rx.put("pdOd", 33.5);
        rx.put("pdOs", 30.5);
        return rx;
    }

    /**
     * 核心断言：进入模型上下文的只有档位，不含任何原始屈光度或瞳距。
     */
    @Test
    @DisplayName("处方摘要不得泄露原始度数")
    void summaryNeverExposesRawPrescription() {
        StoreClient storeClient = mock(StoreClient.class);
        when(storeClient.latestOptometry()).thenReturn(R.ok(prescription()));

        GetPrescriptionSummaryTool tool = new GetPrescriptionSummaryTool(storeClient);
        Object result = tool.invoke(Map.of());
        String json = String.valueOf(result);

        // 具体数值一律不得出现
        assertFalse(json.contains("5.25"), "球镜数值泄露: " + json);
        assertFalse(json.contains("2.75"), "柱镜数值泄露: " + json);
        assertFalse(json.contains("64.0"), "瞳距泄露: " + json);
        assertFalse(json.contains("33.5"), "单眼瞳距泄露: " + json);

        // 档位必须给出
        assertTrue(json.contains("高度近视"), "应给出屈光档位: " + json);
        assertTrue(json.contains("高度散光"), "应给出散光档位: " + json);
        assertTrue(json.contains("老视"), "应提示老视: " + json);
    }

    /**
     * 推荐结果必须来自交易服务的确定性计算，工具只做搬运与解释。
     */
    @Test
    @DisplayName("镜片推荐严格采用计算服务返回的结论")
    void recommendLensUsesCalculatedResult() {
        StoreClient storeClient = mock(StoreClient.class);
        when(storeClient.latestOptometry()).thenReturn(R.ok(prescription()));

        TradeClient tradeClient = mock(TradeClient.class);
        Map<String, Object> calc = new LinkedHashMap<>();
        calc.put("recommendIndex", "1.74");
        calc.put("lensType", "CUSTOM");
        calc.put("expectDays", 7);
        calc.put("dmin", 78.2);
        when(tradeClient.product(1L, null)).thenReturn(R.ok(Map.of("category", "FRAME")));
        when(tradeClient.lensAdvise(any())).thenReturn(R.ok(calc));

        RecommendLensTool tool = new RecommendLensTool(storeClient, tradeClient);
        Object result = tool.invoke(Map.of("spuId", 1));
        String json = String.valueOf(result);

        assertTrue(json.contains("1.74"), "应采用计算出的折射率: " + json);
        assertTrue(json.contains("定制片"), "应识别为定制片: " + json);
        assertTrue(json.contains("7 天"), "应采用计算出的工期: " + json);
        // 推荐结论里同样不得出现原始度数
        assertFalse(json.contains("5.25"), "推荐结果泄露球镜: " + json);
    }

    /**
     * 处方不存在时不能编造，必须明确返回失败。
     */
    @Test
    @DisplayName("没有处方时明确失败而不是编造")
    void summaryFailsWhenNoPrescription() {
        StoreClient storeClient = mock(StoreClient.class);
        when(storeClient.latestOptometry()).thenReturn(R.fail("暂无已提交的验光记录"));

        GetPrescriptionSummaryTool tool = new GetPrescriptionSummaryTool(storeClient);
        Object result = tool.invoke(Map.of());

        assertEquals(Boolean.FALSE, ((Map<?, ?>) result).get("ok"));
    }
}
