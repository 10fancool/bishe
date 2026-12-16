package com.mingliang.agent.tool;

import com.mingliang.agent.client.StoreClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 仅生成候选，确认由界面调用门店预约接口。模型没有写入通道。 */
@Component
@RequiredArgsConstructor
public class CreateAppointmentTool implements AgentTool {
    private final StoreClient storeClient;

    @Override
    public String name() {
        return "create_appointment";
    }

    @Override
    public String description() {
        return "按指定日期准备预约候选，不提交预约。顾客必须在界面核对时段后确认。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("date", Map.of("type", "string", "description", "yyyy-MM-dd"),
                "storeId", Map.of("type", "integer"),
                "optometristId", Map.of("type", "integer"),
                "slotId", Map.of("type", "integer"));
    }

    @Override
    public List<String> required() {
        return List.of("date");
    }

    @Override
    public List<Map<String, Object>> invoke(Map<String, Object> args) {
        LocalDate date = LocalDate.parse(String.valueOf(args.get("date")));
        if (date.isBefore(LocalDate.now(ZoneId.of("Asia/Shanghai")))) return List.of();
        var stores = AgentTool.requireData(storeClient.availability(date.toString()));
        List<Map<String, Object>> choices = new ArrayList<>();
        for (var store : stores) {
            if (!matches(args, store, "storeId") || !(store.get("slots") instanceof List<?> slots)) continue;
            for (Object item : slots) {
                if (!(item instanceof Map<?, ?> slot) || !"AVAILABLE".equals(slot.get("state"))
                        || !matches(args, slot, "optometristId") || !matches(args, slot, "slotId")
                        || slot.get("optometristName") == null || slot.get("optometristName").toString().isBlank()) continue;
                choices.add(Map.of("date", date.toString(), "storeId", store.get("storeId"),
                        "storeName", store.get("storeName"), "slotId", slot.get("slotId"),
                        "optometristId", slot.get("optometristId"), "optometristName", slot.get("optometristName"),
                        "startTime", slot.get("startTime"), "endTime", slot.get("endTime")));
                if (choices.size() == 5) return choices;
            }
        }
        return choices;
    }

    private boolean matches(Map<String, Object> args, Map<?, ?> row, String key) {
        return args.get(key) == null || args.get(key).toString().equals(String.valueOf(row.get(key)));
    }
}
