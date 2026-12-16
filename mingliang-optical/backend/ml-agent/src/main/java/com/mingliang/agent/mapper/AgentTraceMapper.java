package com.mingliang.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.agent.entity.AgentTrace;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.Map;

@Mapper
public interface AgentTraceMapper extends BaseMapper<AgentTrace> {

    @Select("""
            SELECT COUNT(*) AS chats,
                   COUNT(DISTINCT session_id) AS sessions,
                   COALESCE(AVG(latency_ms),0) AS avgLatencyMs,
                   COALESCE(SUM(COALESCE(JSON_LENGTH(tool_calls),0)),0) AS toolCalls,
                   COALESCE(SUM(CASE WHEN JSON_LENGTH(tool_calls)>0 THEN 1 ELSE 0 END),0) AS toolChats,
                   COALESCE(SUM(CASE WHEN JSON_LENGTH(tool_calls)>0 AND success=1 THEN 1 ELSE 0 END),0) AS toolSuccessChats,
                   COALESCE(SUM(fallback=1),0) AS fallbackCount,
                   COALESCE(SUM(success=0),0) AS failedChats
            FROM agent_trace
            WHERE create_time >= #{from} AND create_time < DATE_ADD(#{to}, INTERVAL 1 DAY)
            """)
    Map<String, Object> overview(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
