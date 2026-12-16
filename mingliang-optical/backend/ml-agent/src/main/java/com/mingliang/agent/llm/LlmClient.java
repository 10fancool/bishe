package com.mingliang.agent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mingliang.agent.config.AgentProperties;
import com.mingliang.common.exception.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 OpenAI 兼容客户端。
 * 只依赖 /v1/chat/completions 一个接口，因此 Ollama、硅基流动、智谱、DeepSeek
 * 这些服务都能直接切换，只要改 base-url 和 model。
 */
@Slf4j
@Component
public class LlmClient {

    private final RestClient restClient;
    /** 探活专用：超时短，避免模型服务卡住时 /ping 也跟着卡 60 秒 */
    private final RestClient probeClient;
    private final AgentProperties props;
    private final ObjectMapper mapper = new ObjectMapper();

    public LlmClient(AgentProperties props) {
        this.props = props;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(props.getTimeoutSeconds()));

        SimpleClientHttpRequestFactory probeFactory = new SimpleClientHttpRequestFactory();
        probeFactory.setConnectTimeout(Duration.ofSeconds(3));
        probeFactory.setReadTimeout(Duration.ofSeconds(10));

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(props.getBaseUrl())
                .requestFactory(factory);

        RestClient.Builder probeBuilder = RestClient.builder()
                .baseUrl(props.getBaseUrl())
                .requestFactory(probeFactory);

        if (props.getApiKey() != null && !props.getApiKey().isBlank()) {
            String auth = "Bearer " + props.getApiKey();
            builder = builder.defaultHeader("Authorization", auth);
            probeBuilder = probeBuilder.defaultHeader("Authorization", auth);
        }
        this.restClient = builder.build();
        this.probeClient = probeBuilder.build();

        log.info("Agent 模型接入: model={}", props.getModel());
    }

    /**
     * 真实连通性探测：发一条最小请求，确认 key、base-url 与模型名都对。
     * 只回答"能不能用"，不参与业务判断。
     */
    private boolean missingCloudKey() {
        return (props.getApiKey() == null || props.getApiKey().isBlank())
                && "api.siliconflow.cn".equalsIgnoreCase(java.net.URI.create(props.getBaseUrl()).getHost());
    }

    public Map<String, Object> probe() {
        if (missingCloudKey()) return Map.of("status", "DOWN", "model", props.getModel(),
                "error", "未配置模型密钥，使用本地业务查询");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("model", props.getModel());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", props.getModel());
        body.put("messages", List.of(Map.of("role", "user", "content", "ping")));
        body.put("max_tokens", 1);
        body.put("stream", false);

        long start = System.currentTimeMillis();
        try {
            String raw = probeClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            JsonNode node = mapper.readTree(raw == null ? "{}" : raw);
            boolean hasChoice = node.path("choices").isArray() && node.path("choices").size() > 0;
            out.put("status", hasChoice ? "UP" : "DEGRADED");
            out.put("latencyMs", System.currentTimeMillis() - start);
            if (!hasChoice) {
                out.put("error", "接口有响应但缺少 choices，可能是模型名不存在");
            }
        } catch (Exception e) {
            out.put("status", "DOWN");
            out.put("latencyMs", System.currentTimeMillis() - start);
            out.put("error", "模型暂不可用，请稍后重试");
        }
        return out;
    }

    public LlmResult chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        return chat(messages, tools, null);
    }

    /**
     * 支持强制指定工具。
     * 当模型在"该算却没算"的时候，仅靠提示词追加一句"请先调工具"并不可靠——
     * 实测它会改口说"请稍等"然后什么也不调。用 tool_choice 直接点名才是确定性的。
     *
     * @param forcedTool 为 null 时保持 auto
     */
    public LlmResult chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                          String forcedTool) {
        if (missingCloudKey()) throw new BizException(503, "未配置模型密钥");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", props.getModel());
        body.put("messages", messages);
        body.put("temperature", props.getTemperature());
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            if (forcedTool == null) {
                body.put("tool_choice", "auto");
            } else {
                body.put("tool_choice", Map.of(
                        "type", "function",
                        "function", Map.of("name", forcedTool)));
            }
        }

        String raw;
        try {
            raw = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (Exception e) {
            log.warn("调用模型失败: {}", e.getClass().getSimpleName());
            throw new BizException(503, "模型服务不可用，请确认 Ollama 已启动或免费模型配置正确");
        }

        try {
            JsonNode root = mapper.readTree(raw);
            JsonNode message = root.path("choices").path(0).path("message");

            String content = message.path("content").isMissingNode() || message.path("content").isNull()
                    ? null : message.path("content").asText();

            List<ToolCall> toolCalls = new ArrayList<>();
            JsonNode calls = message.path("tool_calls");
            if (calls.isArray()) {
                for (JsonNode c : calls) {
                    toolCalls.add(new ToolCall(
                            c.path("id").asText(),
                            c.path("function").path("name").asText(),
                            c.path("function").path("arguments").asText()
                    ));
                }
            }

            int tokens = root.path("usage").path("total_tokens").asInt(0);
            if (toolCalls.isEmpty() && (content == null || content.isBlank())) {
                throw new IllegalArgumentException("空回复");
            }
            return new LlmResult(content, toolCalls, tokens);

        } catch (Exception e) {
            log.warn("解析模型响应失败: {}", e.getClass().getSimpleName());
            throw new BizException(502, "模型响应解析失败");
        }
    }

    public String modelName() {
        return props.getModel();
    }

    public record ToolCall(String id, String name, String arguments) {
    }

    public record LlmResult(String content, List<ToolCall> toolCalls, int tokens) {
        public boolean hasToolCalls() {
            return toolCalls != null && !toolCalls.isEmpty();
        }
    }
}
