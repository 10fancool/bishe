package com.mingliang.agent.tool;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.agent.entity.AgentKnowledge;
import com.mingliang.agent.mapper.AgentKnowledgeMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 镜片参数知识工具：解释 1.56 / 1.60 / 1.67 / 1.74 的差别与适用场景。
 *
 * 答案来自知识库条目而不是模型记忆——镜片参数说错会直接影响顾客选择，
 * 而且这类事实性内容最容易出现"听起来很懂但数字是编的"。
 */
@Component
@RequiredArgsConstructor
public class ExplainLensIndexTool implements AgentTool {

    private final AgentKnowledgeMapper knowledgeMapper;

    @Override
    public String name() {
        return "explain_lens_index";
    }

    @Override
    public String description() {
        return "解释镜片折射率 1.56、1.60、1.67、1.74 的区别与适用场景，也可解释防蓝光、渐进多焦点等镜片类型。"
                + "用户问『1.67 和 1.60 差在哪』『防蓝光有用吗』时调用。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("keyword", Map.of(
                "type", "string",
                "description", "要了解的关键词，例如 1.67、折射率、防蓝光、渐进；不填则返回全部镜片知识"));
    }

    @Override
    public Object invoke(Map<String, Object> args) {
        Object raw = args.get("keyword");
        String keyword = raw == null ? "" : String.valueOf(raw).trim();

        List<AgentKnowledge> all = knowledgeMapper.selectList(
                Wrappers.<AgentKnowledge>lambdaQuery()
                        .eq(AgentKnowledge::getCategory, "镜片参数"));

        List<Map<String, String>> items = new ArrayList<>();
        for (AgentKnowledge k : all) {
            String title = k.getTitle() == null ? "" : k.getTitle();
            String content = k.getContent() == null ? "" : k.getContent();
            boolean hit = keyword.isEmpty()
                    || title.contains(keyword)
                    || content.contains(keyword);
            if (hit) {
                items.add(Map.of("出处", title, "内容",
                        content.length() > 240 ? content.substring(0, 240) + "…" : content));
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("关键词", keyword.isEmpty() ? "（全部）" : keyword);
        out.put("条目", items);
        out.put("提示", items.isEmpty()
                ? "知识库里没有匹配条目，请如实说明不了解，不要自行编造参数。"
                : "请依据这些条目回答，并说明内容以门店验配师确认为准。");
        return out;
    }
}
