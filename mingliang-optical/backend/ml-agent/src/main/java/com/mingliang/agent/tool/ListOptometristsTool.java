package com.mingliang.agent.tool;

import com.mingliang.agent.client.StoreClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ListOptometristsTool implements AgentTool {

    private final StoreClient storeClient;

    @Override
    public String name() {
        return "list_optometrists";
    }

    @Override
    public String description() {
        return "查询某家门店的验光师，返回验光师 id、姓名、职称、从业年限、擅长方向。用户想选验光师时调用。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("storeId", Map.of(
                "type", "integer",
                "description", "门店 id，可先通过 search_stores 获取"));
    }

    @Override
    public List<String> required() {
        return List.of("storeId");
    }

    @Override
    public Object invoke(Map<String, Object> args) {
        Long storeId = Long.valueOf(String.valueOf(args.get("storeId")));
        List<Map<String, Object>> list = AgentTool.requireData(storeClient.listOptometrists(storeId));
        return list == null ? List.of() : list;
    }
}
