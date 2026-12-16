package com.mingliang.agent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mingliang.agent.config.AgentProperties;
import com.mingliang.agent.dto.ChatRequest;
import com.mingliang.agent.entity.AgentTrace;
import com.mingliang.agent.llm.LlmClient;
import com.mingliang.agent.mapper.AgentTraceMapper;
import com.mingliang.agent.tool.ToolRegistry;
import com.mingliang.agent.vo.ChatVO;
import com.mingliang.common.context.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 编排核心：模型 → 工具 → 模型 → 最终回答。
 * 自己实现这一层的好处是每一步都可见、可记录、可调试。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentService {

    private final LlmClient llmClient;
    private final ToolRegistry toolRegistry;
    private final AgentProperties properties;
    private final AgentTraceMapper traceMapper;
    private final ObjectMapper objectMapper;
    private final FallbackAgent fallbackAgent;

    private static final String UNAVAILABLE = "暂时无法完成查询，请稍后重试或前往对应业务页面核对。";

    public ChatVO chat(String sessionId, ChatRequest request, Long memberId) {
        long start = System.currentTimeMillis();
        var steps = new ArrayList<Map<String, Object>>();
        var args = fallbackAgent.context(request, memberId);
        var usage = new Usage();
        boolean fallback = false;
        String source = "DIRECT";
        boolean success = true;
        FallbackAgent.Reply reply;
        try {
            reply = fallbackAgent.direct(request, args, steps);
            if (reply == null) {
                try {
                    reply = askModel(request, args, steps, usage);
                    source = "MODEL";
                } catch (RuntimeException e) {
                    if (!properties.isFallbackEnabled()) throw e;
                    log.warn("模型未能完成回答，转本地查询: {}", e.getClass().getSimpleName());
                    fallback = true;
                    source = "FALLBACK";
                    reply = fallbackAgent.answer(request.message(), args, steps);
                }
            }
        } catch (RuntimeException e) {
            log.warn("顾问查询失败: {}", e.getClass().getSimpleName());
            success = false;
            source = "UNAVAILABLE";
            reply = new FallbackAgent.Reply(UNAVAILABLE);
        }
        long latency = System.currentTimeMillis() - start;
        saveTrace(sessionId, memberId, request.message(), reply.answer(), steps, usage.tokens, latency, success, fallback);
        return new ChatVO(reply.answer(), steps, llmClient.modelName(), usage.tokens, latency, fallback, source, reply.slots());
    }

    private static class Usage {
        int tokens;
    }

    private FallbackAgent.Reply askModel(ChatRequest request, Map<String, Object> context,
                                          List<Map<String, Object>> steps, Usage usage) {
        List<Map<String, Object>> messages = new ArrayList<>();
        var page = new LinkedHashMap<>(context);
        page.remove("memberId");
        page.remove("recordId");
        messages.add(message("system", properties.getSystemPrompt() + "\n上海日期 "
                + LocalDate.now(ZoneId.of("Asia/Shanghai")) + "，当前页面 " + toJson(page)
                + "。身份和处方由系统绑定，不要猜测编号。"));
        messages.add(message("user", redact(request.message())));
        var definitions = toolRegistry.definitions();
        var seen = new java.util.HashSet<String>();
        for (int round = 0; round < properties.getMaxSteps(); round++) {
            var result = llmClient.chat(messages, definitions);
            usage.tokens += result.tokens();
            if (!result.hasToolCalls()) {
                String answer = result.content();
                if (answer == null || answer.isBlank() || answer.matches("(?s).*(预约成功|已.{0,6}预约成功|已为.{0,5}预约|已下单|已付款).*")) {
                    throw new IllegalStateException("无法确认的结果");
                }
                return new FallbackAgent.Reply(redact(answer));
            }
            messages.add(assistantWithToolCalls(result));
            for (var call : result.toolCalls()) {
                String name = call.name();
                if (!toolRegistry.names().contains(name) || steps.size() >= properties.getMaxSteps()) {
                    throw new IllegalArgumentException("无法继续调用工具");
                }
                var args = new LinkedHashMap<>(parseArgs(call.arguments()));
                // 模型不能更换会员、指定未选择的报告或虚构订单号。
                args.remove("recordId");
                args.remove("spuId");
                args.putAll(context);
                if ("get_order_progress".equals(name)) {
                    return new FallbackAgent.Reply("请提供完整的 MO 订单号。");
                }
                if ("recommend_lens".equals(name)) return fallbackAgent.lens(context, steps);
                if ("create_appointment".equals(name)) {
                    args.putIfAbsent("date", request.date() == null
                            ? LocalDate.now(ZoneId.of("Asia/Shanghai")).toString() : request.date().toString());
                    return fallbackAgent.booking(args, steps);
                }
                if (!seen.add(name + toJson(new java.util.TreeMap<>(args)))) {
                    throw new IllegalStateException("重复工具请求");
                }
                steps.add(Map.of("tool", name));
                var output = toolRegistry.invoke(name, args);
                messages.add(Map.of("role", "tool", "tool_call_id", call.id(), "content", toJson(output)));
            }
        }
        throw new IllegalStateException("工具调用已达上限");
    }

    private String redact(String text) {
        return text.replaceAll("(?<!\\d)(?:\\d{17}[0-9Xx]|1[3-9]\\d{9})(?!\\d)", "[已隐藏]")
                .replaceAll("(?i)(取镜码|验证码|瞳距|球镜|柱镜|轴位|\\bPD|\\bSPH|\\bCYL)\\s*[为是:=：]?\\s*[-+]?\\d+(?:\\.\\d+)?", "$1[已隐藏]");
    }

    private Map<String, Object> message(String role, String content) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    private Map<String, Object> assistantWithToolCalls(LlmClient.LlmResult result) {
        List<Map<String, Object>> calls = new ArrayList<>();
        for (LlmClient.ToolCall c : result.toolCalls()) {
            Map<String, Object> fn = new LinkedHashMap<>();
            fn.put("name", c.name());
            fn.put("arguments", c.arguments());

            Map<String, Object> one = new LinkedHashMap<>();
            one.put("id", c.id());
            one.put("type", "function");
            one.put("function", fn);
            calls.add(one);
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", "assistant");
        m.put("content", result.content() == null ? "" : result.content());
        m.put("tool_calls", calls);
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseArgs(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("无效工具参数");
        }
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private void saveTrace(String sessionId, Long memberId, String question, String answer,
                           List<Map<String, Object>> steps, int tokens, long latency,
                           boolean success, boolean fallback) {
        try {
            AgentTrace trace = new AgentTrace();
            trace.setSessionId(sessionId);
            // 发起人信息取自当前登录上下文，不接受调用方传入，避免伪造
            trace.setUserId(UserContext.userId());
            trace.setMemberId(memberId);
            trace.setRoles(String.join(",", UserContext.roles()));
            trace.setQuestion(redact(question));
            String safeAnswer = redact(answer);
            trace.setAnswer(safeAnswer.substring(0, safeAnswer.offsetByCodePoints(0,
                    Math.min(2000, safeAnswer.codePointCount(0, safeAnswer.length())))));
            trace.setToolCalls(toJson(steps));
            trace.setTokens(tokens);
            trace.setLatencyMs(latency);
            trace.setSuccess(success ? 1 : 0);
            trace.setFallback(fallback ? 1 : 0);
            traceMapper.insert(trace);
        } catch (Exception e) {
            log.warn("写入 agent_trace 失败: {}", e.getClass().getSimpleName());
        }
    }
}
