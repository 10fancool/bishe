package com.mingliang.agent.tool;

import com.mingliang.agent.client.StoreClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class SearchStoresTool implements AgentTool {

    private final StoreClient storeClient;

    @Override
    public String name() {
        return "search_stores";
    }

    @Override
    public String description() {
        return "查询门店列表，可按门店名称关键词过滤。返回门店 id、名称、地址、营业时间。用户问“有哪些门店”“中华城店在哪”时调用。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("keyword", Map.of(
                "type", "string",
                "description", "门店名称关键词，可为空；为空时返回全部门店"));
    }

    @Override
    public Object invoke(Map<String, Object> args) {
        Object kwObj = args.get("keyword");
        String keyword = kwObj == null ? "" : String.valueOf(kwObj);

        List<Map<String, Object>> stores = AgentTool.requireData(storeClient.listStores());
        if (stores == null) {
            return List.of();
        }
        return stores.stream()
                .filter(s -> keyword.isBlank() || String.valueOf(s.get("name")).contains(keyword))
                .toList();
    }
}
