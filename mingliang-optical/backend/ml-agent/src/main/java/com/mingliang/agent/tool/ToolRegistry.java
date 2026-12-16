package com.mingliang.agent.tool;

import com.mingliang.common.exception.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 工具注册中心：把 Spring 容器里的 AgentTool 转成 OpenAI function 定义。
 */
@Slf4j
@Component
public class ToolRegistry {

    private final Map<String, AgentTool> tools;

    public ToolRegistry(List<AgentTool> toolList) {
        this.tools = toolList.stream()
                .collect(Collectors.toMap(AgentTool::name, t -> t, (a, b) -> a, LinkedHashMap::new));
        log.info("工具注册完成，共 {} 个: {}", tools.size(), tools.keySet());
    }

    public List<Map<String, Object>> definitions() {
        List<Map<String, Object>> defs = new ArrayList<>();

        for (AgentTool tool : tools.values()) {
            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("type", "object");
            parameters.put("properties", tool.parameters());
            parameters.put("required", tool.required());

            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", tool.name());
            function.put("description", tool.description());
            function.put("parameters", parameters);

            Map<String, Object> def = new LinkedHashMap<>();
            def.put("type", "function");
            def.put("function", function);
            defs.add(def);
        }
        return defs;
    }

    public Object invoke(String name, Map<String, Object> args) {
        AgentTool tool = tools.get(name);
        if (tool == null) {
            throw new BizException("未知工具: " + name);
        }
        return tool.invoke(args);
    }

    public List<String> names() {
        return new ArrayList<>(tools.keySet());
    }
}
