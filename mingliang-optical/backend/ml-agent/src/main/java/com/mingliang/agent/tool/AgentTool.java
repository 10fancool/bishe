package com.mingliang.agent.tool;

import com.mingliang.common.result.R;
import com.mingliang.common.exception.BizException;
import java.util.List;
import java.util.Map;

/**
 * 一个可被大模型调用的工具。
 * 新增工具只需要实现这个接口并注册成 Spring Bean，无需改动编排逻辑。
 */
public interface AgentTool {

    static <T> T requireData(R<T> response) {
        if (response == null || response.getCode() != 0 || response.getData() == null) {
            throw new BizException(503, "服务暂不可用，请稍后再试");
        }
        return response.getData();
    }

    static boolean sameMember(Map<String, Object> args, Map<?, ?> data) {
        return !args.containsKey("memberId") || args.get("memberId").toString().equals(String.valueOf(data.get("memberId")));
    }

    String name();

    String description();

    /** JSON Schema 的 properties 部分 */
    Map<String, Object> parameters();

    default List<String> required() {
        return List.of();
    }

    Object invoke(Map<String, Object> args);
}
