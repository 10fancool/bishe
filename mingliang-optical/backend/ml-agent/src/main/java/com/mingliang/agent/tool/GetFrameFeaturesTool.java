package com.mingliang.agent.tool;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.agent.client.TradeClient;
import com.mingliang.agent.entity.AgentKnowledge;
import com.mingliang.agent.mapper.AgentKnowledgeMapper;
import com.mingliang.agent.service.PrescriptionGrader;
import com.mingliang.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 镜架讲解工具。
 *
 * 卖点只来自两处：商品表里的结构化字段，以及知识库里的条目。
 * 模型不能用一句 spec 字符串自由发挥——那是幻觉的源头，
 * 而且答辩时经不起"这个结论哪来的"这一问。
 * 返回的每条知识都带 title，作为可追溯的出处。
 */
@Component
@RequiredArgsConstructor
public class GetFrameFeaturesTool implements AgentTool {

    private final TradeClient tradeClient;
    private final AgentKnowledgeMapper knowledgeMapper;

    @Override
    public String name() {
        return "get_frame_features";
    }

    @Override
    public String description() {
        return "查询一副镜架的材质、框型、适合脸型、重量、尺寸与售价，并给出相关材质/框型知识条目。"
                + "用户问『这副框有什么优点』『适合什么脸型』『这副框适合我吗』时调用。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("spuId", Map.of("type", "integer", "description", "镜架商品编号（SPU id）"));
        props.put("storeId", Map.of("type", "integer", "description", "门店编号，用于判断是否有货"));
        return props;
    }

    @Override
    public List<String> required() {
        return List.of("spuId");
    }

    @Override
    public Object invoke(Map<String, Object> args) {
        BigDecimal spuId = PrescriptionGrader.number(args.get("spuId"));
        if (spuId == null) {
            return Map.of("ok", false, "msg", "请先指定镜架编号");
        }
        BigDecimal storeId = PrescriptionGrader.number(args.get("storeId"));

        R<Map<String, Object>> resp;
        try {
            resp = tradeClient.product(spuId.longValue(),
                    storeId == null ? null : storeId.longValue());
        } catch (Exception e) {
            return Map.of("ok", false, "msg", "商品服务暂不可用");
        }
        if (resp == null || resp.getCode() != 0 || resp.getData() == null) {
            return Map.of("ok", false, "msg", "没有找到这副镜架，可能已下架");
        }

        Map<String, Object> p = resp.getData();
        String material = str(p.get("material"));
        String frameShape = str(p.get("frameShape"));
        String faceFit = str(p.get("faceFit"));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("名称", str(p.get("name")));
        out.put("品牌", str(p.get("brand")));
        out.put("材质", material.isEmpty() ? "未录入" : material);
        out.put("框型", frameShape.isEmpty() ? "未录入" : frameShape);
        out.put("适合脸型", faceFit.isEmpty() ? "未录入" : faceFit);
        out.put("重量", p.get("weightG") == null ? "未录入" : p.get("weightG") + " g");

        Object a = p.get("frameWidthA");
        Object dbl = p.get("frameBridgeDbl");
        Object b = p.get("frameHeightB");
        if (a != null && dbl != null) {
            String size = "镜圈宽 " + a + "mm、鼻梁距 " + dbl + "mm";
            if (b != null) {
                size += "、框高 " + b + "mm";
            }
            out.put("尺寸", size);
        } else {
            out.put("尺寸", "未录入，无法计算镜片直径");
        }

        out.put("在售规格", skuBrief(p.get("skus")));
        out.put("相关知识点", relatedKnowledge(material, frameShape, faceFit));
        out.put("边界", "以上为商品与验配知识说明，不构成医学建议。");
        return out;
    }

    /** 从知识库挑 2–3 条与材质/框型/脸型相关的条目，作为可追溯出处 */
    private List<Map<String, String>> relatedKnowledge(String material, String frameShape, String faceFit) {
        List<AgentKnowledge> all = knowledgeMapper.selectList(
                Wrappers.<AgentKnowledge>lambdaQuery()
                        .in(AgentKnowledge::getCategory, List.of("镜架材质", "镜架框型", "镜架与脸型")));

        List<Map<String, String>> result = new ArrayList<>();
        for (AgentKnowledge k : all) {
            String title = k.getTitle() == null ? "" : k.getTitle();
            boolean hit = (!material.isEmpty() && (title.equals(material) || title.contains(material)))
                    || (!frameShape.isEmpty() && containsAny(title, frameShape))
                    || (!faceFit.isEmpty() && (faceFit.contains(title) || title.contains(faceFit)));
            if (hit) {
                result.add(Map.of("出处", title, "内容", trim(k.getContent())));
            }
            if (result.size() >= 3) {
                break;
            }
        }
        return result;
    }

    /** "全框 方框" 这种组合值，按空格拆开逐词匹配 */
    private boolean containsAny(String title, String composite) {
        for (String token : composite.split("[\\s、,，/]+")) {
            if (token.length() >= 2 && title.contains(token)) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private String skuBrief(Object skus) {
        if (!(skus instanceof List<?> list) || list.isEmpty()) {
            return "暂无在售规格";
        }
        StringBuilder sb = new StringBuilder();
        for (Object o : list) {
            if (o instanceof Map<?, ?> m) {
                if (!sb.isEmpty()) {
                    sb.append("；");
                }
                sb.append(str(m.get("spec"))).append(" ¥").append(str(m.get("price")));
            }
        }
        return sb.toString();
    }

    private String trim(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 220 ? s.substring(0, 220) + "…" : s;
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
