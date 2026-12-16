package com.mingliang.agent.tool;

import com.mingliang.agent.client.StoreClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class QuerySlotsTool implements AgentTool {

    private final StoreClient storeClient;

    @Override
    public String name() {
        return "query_slots";
    }

    @Override
    public String description() {
        return "查询某位验光师某天的可预约号源，返回号源 id、开始时间、状态。仅 AVAILABLE 可以预约，FULL 也可能已过点。日期格式 yyyy-MM-dd，不传默认今天。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "optometristId", Map.of("type", "integer", "description", "验光师 id"),
                "date", Map.of("type", "string", "description", "日期 yyyy-MM-dd，可为空，默认今天"));
    }

    @Override
    public List<String> required() {
        return List.of("optometristId");
    }

    @Override
    public Object invoke(Map<String, Object> args) {
        Long optometristId = Long.valueOf(String.valueOf(args.get("optometristId")));
        Object dateObj = args.get("date");
        String date = (dateObj == null || String.valueOf(dateObj).isBlank())
                ? LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString()
                : String.valueOf(dateObj);

        List<Map<String, Object>> slots = AgentTool.requireData(storeClient.listSlots(optometristId, date));
        return slots == null ? List.of() : slots;
    }
}
