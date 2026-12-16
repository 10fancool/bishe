package com.mingliang.agent.service;

import com.mingliang.agent.client.StoreClient;
import com.mingliang.agent.mapper.AgentTraceMapper;
import com.mingliang.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** 智能体运行统计：直接基于 agent_trace 聚合，不引入额外监控中间件。 */
@Service
@RequiredArgsConstructor
public class AgentMetricsService {

    private final AgentTraceMapper traceMapper;
    private final StoreClient storeClient;

    public Map<String, Object> metrics(LocalDate from, LocalDate to) {
        Map<String, Object> source = traceMapper.overview(from, to);
        Map<String, Object> result = new LinkedHashMap<>();
        long chats = number(source.get("chats"));
        long sessions = number(source.get("sessions"));
        long toolChats = number(source.get("toolChats"));
        long failedChats = number(source.get("failedChats"));
        result.put("dateFrom", from);
        result.put("dateTo", to);
        result.put("chats", chats);
        result.put("sessions", sessions);
        result.put("avgLatencyMs", source.get("avgLatencyMs"));
        result.put("toolCalls", number(source.get("toolCalls")));
        result.put("toolChats", toolChats);
        result.put("toolSuccessRate", rate(number(source.get("toolSuccessChats")), toolChats));
        result.put("successRate", rate(chats - failedChats, chats));
        result.put("failedChats", failedChats);
        result.put("fallbackCount", number(source.get("fallbackCount")));
        long conversions = conversions(from, to);
        result.put("appointmentConversions", conversions);
        result.put("conversionRate", rate(conversions, sessions));
        return result;
    }

    private long conversions(LocalDate from, LocalDate to) {
        try {
            R<Long> response = storeClient.agentConversions(from.toString(), to.toString());
            return response != null && response.getCode() == 0 && response.getData() != null
                    ? response.getData() : 0L;
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    private Double rate(long numerator, long denominator) {
        return denominator <= 0 ? null : Math.round(numerator * 10000.0 / denominator) / 100.0;
    }

    private long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }
}
