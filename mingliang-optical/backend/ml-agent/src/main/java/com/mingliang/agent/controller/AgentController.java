package com.mingliang.agent.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.agent.dto.ChatRequest;
import com.mingliang.agent.llm.LlmClient;
import com.mingliang.agent.service.AgentService;
import com.mingliang.agent.service.AgentMetricsService;
import com.mingliang.agent.tool.ToolRegistry;
import com.mingliang.agent.vo.ChatVO;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/agent")
@RequiredArgsConstructor
public class AgentController {

    private final AgentService agentService;
    private final AgentMetricsService metricsService;
    private final ToolRegistry toolRegistry;
    private final LlmClient llmClient;

    /** 对话入口 */
    @PostMapping("/chat")
    public R<ChatVO> chat(@Valid @RequestBody ChatRequest request) {
        String sessionId = (request.sessionId() == null || request.sessionId().isBlank())
                ? UUID.randomUUID().toString().substring(0, 8)
                : request.sessionId();
        Long memberId = resolveMemberId(request.memberId());
        return R.ok(agentService.chat(sessionId, request, memberId));
    }

    /**
     * 解析本次对话的会员身份。
     * 顾客只能以自己的身份对话，请求体里的 memberId 一律忽略（防止伪造查看他人处方）；
     * 员工代客场景才允许显式指定权益会员，且必须已登录为员工角色。
     */
    private Long resolveMemberId(Long requested) {
        Long self = UserContext.memberId();
        if (self != null) {
            return self;
        }
        boolean staff = UserContext.hasRole(SALES) || UserContext.hasRole(STORE_MGR)
                || UserContext.hasRole(HQ_OPS) || UserContext.hasRole(SYS_ADMIN);
        if (!staff) {
            throw new BizException("无法确定会员身份，请使用顾客账号登录后再试");
        }
        if (requested == null) {
            throw new BizException("代客对话需指定权益会员；请在员工端选择会员后进入");
        }
        return requested;
    }

    /** 工具清单，答辩演示“模型能看到哪些能力” */
    @GetMapping("/tools")
    public R<List<Map<String, Object>>> tools() {
        return R.ok(toolRegistry.definitions());
    }

    /** 健康探针：确认模型是否真的连通，以及当前注册了哪些工具 */
    @GetMapping("/ping")
    public R<Map<String, Object>> ping() {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("tools", toolRegistry.names());
        out.putAll(llmClient.probe());
        return R.ok(out);
    }

    /** 智能体运行统计：对话量、耗时、工具调用、兜底与预约转化。 */
    @GetMapping("/metrics")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<Map<String, Object>> metrics(@RequestParam(required = false) String dateFrom,
                                          @RequestParam(required = false) String dateTo) {
        LocalDate to = dateTo == null || dateTo.isBlank() ? LocalDate.now() : LocalDate.parse(dateTo);
        LocalDate from = dateFrom == null || dateFrom.isBlank() ? to.minusDays(29) : LocalDate.parse(dateFrom);
        if (from.isAfter(to)) throw new BizException(400, "开始日期不能晚于结束日期");
        return R.ok(metricsService.metrics(from, to));
    }
}
