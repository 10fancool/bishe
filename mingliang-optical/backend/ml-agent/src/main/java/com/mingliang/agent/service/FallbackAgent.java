package com.mingliang.agent.service;

import com.mingliang.agent.dto.ChatRequest;
import com.mingliang.agent.entity.AgentKnowledge;
import com.mingliang.agent.mapper.AgentKnowledgeMapper;
import com.mingliang.agent.tool.ToolRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 对订单、可预约时段和个性化计算直接展示业务结果。模型离线时也使用同一组工具。 */
@Component
@RequiredArgsConstructor
public class FallbackAgent {
    private static final Pattern ORDER = Pattern.compile("MO[0-9a-zA-Z]{6,32}(?![0-9a-zA-Z])");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern FRAME = Pattern.compile("(?i)(?:spuId|镜架编号)\\s*[=:：]?\\s*([1-9]\\d{0,17})");
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private final ToolRegistry tools;
    private final AgentKnowledgeMapper knowledgeMapper;

    public record Reply(String answer, List<Map<String, Object>> slots) {
        Reply(String answer) {
            this(answer, List.of());
        }
    }

    Map<String, Object> context(ChatRequest request, Long memberId) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("memberId", memberId);
        if (request.storeId() != null) args.put("storeId", request.storeId());
        if (request.recordId() != null) args.put("recordId", request.recordId());
        Matcher frame = FRAME.matcher(request.message());
        if (frame.find()) args.put("spuId", Long.valueOf(frame.group(1)));
        else if (request.spuId() != null) args.put("spuId", request.spuId());
        return args;
    }

    Reply direct(ChatRequest request, Map<String, Object> args, List<Map<String, Object>> steps) {
        String q = request.message();
        Matcher order = ORDER.matcher(q);
        if (order.find()) {
            args.put("orderNo", order.group());
            var result = call("get_order_progress", args, steps);
            if (result.containsKey("error")) return new Reply(result.get("error").toString());
            return new Reply("订单状态为「" + result.get("statusLabel") + "」。" + result.get("pendingAction"));
        }
        if (q.matches("(?s).*(取消预约|改约|改签|我的预约|预约记录|已预约).*")) {
            return new Reply("请在预约页的「我的预约」中核对记录并办理变更。");
        }
        if (q.matches("(?s).*(预约|号源|可约|约个|约明天|约今天|约后天).*")) {
            Matcher date = DATE.matcher(q);
            LocalDate today = LocalDate.now(SHANGHAI);
            LocalDate day = request.date() == null ? today : request.date();
            if (date.find()) {
                try {
                    day = LocalDate.parse(date.group());
                } catch (java.time.format.DateTimeParseException e) {
                    return new Reply("请检查日期，例如 2027-03-15。");
                }
            } else if (q.contains("后天")) day = today.plusDays(2);
            else if (q.contains("明天")) day = today.plusDays(1);
            else if (q.contains("今天")) day = today;
            args.put("date", day.toString());
            return booking(args, steps);
        }
        if (q.matches("(?s).*(折射率|工期|几天|多久能取|多久能拿|库存片|定制片|配什么镜片|镜片推荐).*")
                && !q.matches("(?s).*(区别|差别|差在哪|对比|是什么|什么意思).*")) {
            return lens(args, steps);
        }
        if (q.matches("(?s).*(订单|取镜进度|物流|加工进度).*")) {
            return new Reply("请复制完整的 MO 订单号，或在「我的订单」查看进度。");
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    Reply booking(Map<String, Object> args, List<Map<String, Object>> steps) {
        steps.add(Map.of("tool", "create_appointment"));
        var slots = (List<Map<String, Object>>) tools.invoke("create_appointment", args);
        String prefix = args.get("date") + (args.containsKey("storeId") ? " 所选门店" : "");
        return new Reply(prefix + (slots.isEmpty() ? "暂无可约时段，请换日期或门店。"
                : "可选时段如下。尚未预约，请核对门店、验光师和时间后确认。"), slots);
    }

    Reply lens(Map<String, Object> args, List<Map<String, Object>> steps) {
        if (!args.containsKey("spuId")) {
            return new Reply(summary(args, steps).answer() + "\n请在商城选一副镜架，点「问顾问」后再询问折射率和工期。");
        }
        var result = call("recommend_lens", args, steps);
        if (!Boolean.TRUE.equals(result.get("ok"))) return new Reply(String.valueOf(result.get("msg")));
        return new Reply("建议折射率 " + result.get("建议折射率") + "，" + result.get("片型")
                + "，预计工期 " + result.get("预计工期") + "。\n最小镜片直径 " + result.get("最小镜片直径")
                + "。\n" + result.get("提醒"));
    }

    private Reply summary(Map<String, Object> args, List<Map<String, Object>> steps) {
        var rx = call("get_prescription_summary", args, steps);
        if (!Boolean.TRUE.equals(rx.get("ok"))) return new Reply(String.valueOf(rx.get("msg")));
        return new Reply(rx.get("验光日期") + " 验光记录显示" + rx.get("屈光程度") + "、" + rx.get("散光程度")
                + "。" + rx.getOrDefault("使用限制", rx.get("复核状态")) + "。具体参数请查看本人报告。");
    }

    @SuppressWarnings("unchecked")
    Reply answer(String q, Map<String, Object> args, List<Map<String, Object>> steps) {
        if (q.contains("门店") || q.contains("店在哪") || q.contains("地址")) {
            steps.add(Map.of("tool", "search_stores"));
            var stores = (List<Map<String, Object>>) tools.invoke("search_stores", args);
            if (stores.isEmpty()) return new Reply("暂无营业门店。");
            StringBuilder text = new StringBuilder();
            for (var s : stores) text.append(s.get("name")).append(" · ").append(s.get("address")).append("\n");
            return new Reply(text.toString().trim());
        }
        if (q.matches("(?s).*(处方|验光报告|度数|散光|瞳距).*")) return summary(args, steps);
        if (args.containsKey("spuId") && q.matches("(?s).*(镜架|镜框|材质|脸型|框型|这副).*")) {
            var frame = call("get_frame_features", args, steps);
            if (!Boolean.TRUE.equals(frame.get("ok"))) return new Reply(String.valueOf(frame.get("msg")));
            String text = frame.get("名称") + "，材质 " + frame.get("材质") + "，框型 " + frame.get("框型")
                    + "，适合脸型 " + frame.get("适合脸型") + "。";
            if (frame.get("相关知识点") instanceof List<?> sources && !sources.isEmpty()
                    && sources.get(0) instanceof Map<?, ?> item) {
                text += "\n参考《" + item.get("出处") + "》" + item.get("内容");
            }
            return new Reply(text + "\n最终以门店验配师确认为准。");
        }
        steps.add(Map.of("tool", "search_knowledge"));
        AgentKnowledge best = null;
        int bestScore = 1;
        for (AgentKnowledge k : knowledgeMapper.selectList(null)) {
            int score = 0;
            String text = k.getTitle() + k.getContent();
            for (int i = 0; i + 2 <= q.length(); i++) {
                if (text.contains(q.substring(i, i + 2))) score++;
            }
            if (score > bestScore) {
                bestScore = score;
                best = k;
            }
        }
        return new Reply(best == null ? "可以问我门店地址、预约验光、镜架特点或订单进度。"
                : "《" + best.getTitle() + "》" + best.getContent());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(String name, Map<String, Object> args, List<Map<String, Object>> steps) {
        steps.add(Map.of("tool", name));
        return (Map<String, Object>) tools.invoke(name, args);
    }
}
