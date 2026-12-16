package com.mingliang.agent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mingliang.agent.client.StoreClient;
import com.mingliang.agent.config.AgentProperties;
import com.mingliang.agent.dto.ChatRequest;
import com.mingliang.agent.entity.AgentTrace;
import com.mingliang.agent.llm.LlmClient;
import com.mingliang.agent.mapper.AgentKnowledgeMapper;
import com.mingliang.agent.mapper.AgentTraceMapper;
import com.mingliang.agent.service.AgentService;
import com.mingliang.agent.service.FallbackAgent;
import com.mingliang.common.result.R;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AgentServiceTest {
    private final StoreClient stores = mock(StoreClient.class);
    private final LlmClient model = mock(LlmClient.class);
    private final AgentTraceMapper traces = mock(AgentTraceMapper.class);
    private final ToolRegistry tools = new ToolRegistry(List.of(
            new GetPrescriptionSummaryTool(stores), new SearchStoresTool(stores), new CreateAppointmentTool(stores)));
    private final AgentService service = new AgentService(model, tools, new AgentProperties(), traces,
            new ObjectMapper(), new FallbackAgent(tools, mock(AgentKnowledgeMapper.class)));

    private ChatRequest request(String message) {
        return new ChatRequest("test", message, null, null, null, 7L, null);
    }

    @Test
    void modelCannotSelectAnotherRecordOrMember() {
        when(stores.optometry(7L)).thenReturn(R.ok(Map.of("memberId", 98, "odSph", -4.75)));
        when(model.chat(anyList(), anyList())).thenReturn(new LlmClient.LlmResult(null, List.of(
                new LlmClient.ToolCall("1", "get_prescription_summary", "{\"memberId\":98,\"recordId\":9}")), 12))
                .thenAnswer(invocation -> {
                    String context = invocation.getArgument(0).toString();
                    assertFalse(context.contains("13800000000") || context.contains("-4.75"));
                    assertTrue(context.contains("暂无可查看"));
                    return new LlmClient.LlmResult("请查看本人报告", List.of(), 8);
                });
        var reply = service.chat("test", request("请帮忙核对信息 13800000000"), 17L);
        verify(stores).optometry(7L);
        verifyNoMoreInteractions(stores);
        assertEquals(20, reply.tokens());
        assertFalse(reply.fallback());
        assertEquals(List.of(Map.of("tool", "get_prescription_summary")), reply.steps());
        var trace = ArgumentCaptor.forClass(AgentTrace.class);
        verify(traces).insert(trace.capture());
        assertFalse(trace.getValue().getQuestion().contains("13800000000"));
        assertFalse(trace.getValue().getToolCalls().contains("recordId"));
    }

    @Test
    void defaultProviderWithoutKeyUsesNoExternalTransport() {
        var client = new LlmClient(new AgentProperties());
        assertEquals("DOWN", client.probe().get("status"));
        assertThrows(com.mingliang.common.exception.BizException.class,
                () -> client.chat(List.of(Map.of("role", "user", "content", "test")), List.of()));
    }

    @Test
    void loopbackModelUsesToolResultThenRecoversFromAnEmptyResponse() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new java.util.concurrent.CopyOnWriteArrayList<String>();
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                String response = switch (requests.size()) {
                    case 1 -> """
                            {"choices":[{"message":{"tool_calls":[{"id":"a","type":"function","function":{"name":"search_stores","arguments":"{}"}}]}}],"usage":{"total_tokens":9}}
                            """;
                    case 2 -> """
                            {"choices":[{"message":{"content":"测试店在示例路"}}],"usage":{"total_tokens":4}}
                            """;
                    default -> "{\"choices\":[]}";
                };
                var bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var config = new AgentProperties();
            config.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
            var agent = new AgentService(new LlmClient(config), tools, config, traces, new ObjectMapper(),
                    new FallbackAgent(tools, mock(AgentKnowledgeMapper.class)));
            when(stores.listStores()).thenReturn(R.ok(List.of(Map.of("name", "测试店", "address", "示例路"))));
            var result = agent.chat("local", request("门店地址，手机号13800000000"), 17L);
            assertEquals("MODEL", result.source());
            assertEquals(13, result.tokens());
            assertEquals("测试店在示例路", result.answer());
            assertFalse(requests.get(0).contains("13800000000"));
            assertTrue(requests.get(1).contains("示例路"));
            var offline = agent.chat("local", request("门店在哪"), 17L);
            assertEquals("FALLBACK", offline.source());
            assertTrue(offline.answer().contains("示例路"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void repeatedCallsStopAndBothFailuresStayPrivate() {
        when(model.chat(anyList(), anyList())).thenReturn(new LlmClient.LlmResult(null,
                List.of(new LlmClient.ToolCall("call", "search_stores", "{}")), 3));
        when(stores.listStores()).thenReturn(R.ok(List.of())).thenThrow(new RuntimeException("secret"));
        var reply = service.chat("test", request("有哪些门店"), 17L);
        assertTrue(reply.fallback());
        assertEquals(6, reply.tokens());
        assertFalse(reply.answer().contains("secret"));
        verify(stores, times(2)).listStores();
    }

    @Test
    void modelBookingOnlyReturnsPublicCandidates() {
        when(model.chat(anyList(), anyList())).thenReturn(new LlmClient.LlmResult(null,
                List.of(new LlmClient.ToolCall("call", "create_appointment", "{\"date\":\"2099-12-31\"}")), 4));
        when(stores.availability("2099-12-31")).thenReturn(R.ok(List.of(Map.of("storeId", 5,
                "storeName", "示例门店", "slots", List.of(Map.of("state", "FULL"))))));
        var reply = service.chat("test", request("想来店里"), 17L);
        verify(stores).availability("2099-12-31");
        verifyNoMoreInteractions(stores);
        assertTrue(reply.slots().isEmpty());
        assertTrue(reply.answer().contains("暂无可约"));
    }
}
