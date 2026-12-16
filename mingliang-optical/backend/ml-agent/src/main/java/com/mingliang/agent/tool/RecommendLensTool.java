package com.mingliang.agent.tool;

import com.mingliang.agent.client.StoreClient;
import com.mingliang.agent.client.TradeClient;
import com.mingliang.agent.service.PrescriptionGrader;
import com.mingliang.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 镜片推荐工具。
 *
 * 设计原则：**推荐值不由模型产生**。
 * 折射率、最小直径、库存片/定制片全部由交易服务的 LensCalculator 用确定性公式算出，
 * 模型只负责把结论讲成人话。模型挂掉时结论依然正确，这一点在答辩时最好讲。
 */
@Component
@RequiredArgsConstructor
public class RecommendLensTool implements AgentTool {

    private final StoreClient storeClient;
    private final TradeClient tradeClient;

    @Override
    public String name() {
        return "recommend_lens";
    }

    @Override
    public String description() {
        return "根据顾客的处方与所选镜架，给出镜片折射率建议、库存片或定制片判断、预计工期与所需最小镜片直径。"
                + "用户问『我该选多少折射率』『这副框配我的度数几天能取』时调用。需要先有镜架（spuId）。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("spuId", Map.of(
                "type", "integer",
                "description", "镜架商品编号（SPU id）"));
        props.put("recordId", Map.of(
                "type", "integer",
                "description", "验光单编号；不填则使用最近一次已提交的记录"));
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
            return Map.of("ok", false, "msg", "请先选定一副镜架");
        }

        Map<String, Object> rx;
        try {
            BigDecimal recordId = PrescriptionGrader.number(args.get("recordId"));
            R<Map<String, Object>> resp = recordId == null
                    ? storeClient.latestOptometry()
                    : storeClient.optometry(recordId.longValue());
            if (resp == null || resp.getCode() != 0 || resp.getData() == null) {
                return Map.of("ok", false, "msg",
                        "没有找到可用于计算的处方，请先完成验光");
            }
            rx = resp.getData();
        } catch (Exception e) {
            return Map.of("ok", false, "msg", "暂时无法读取处方");
        }

        if (!AgentTool.sameMember(args, rx)) return Map.of("ok", false, "msg", "未找到本人的有效处方");
        String restriction = PrescriptionGrader.restriction(rx);
        if (restriction != null) return Map.of("ok", false, "msg", restriction);

        var frame = tradeClient.product(spuId.longValueExact(), null);
        if (frame == null || frame.getCode() != 0 || frame.getData() == null
                || !"FRAME".equals(frame.getData().get("category"))) {
            return Map.of("ok", false, "msg", "请重新选择在售的镜架");
        }

        // 取等效球镜更强的一只眼作为计算依据：厚度由最陡的方向决定，宁可保守
        BigDecimal odSph = PrescriptionGrader.number(rx.get("odSph"));
        BigDecimal odCyl = PrescriptionGrader.number(rx.get("odCyl"));
        BigDecimal osSph = PrescriptionGrader.number(rx.get("osSph"));
        BigDecimal osCyl = PrescriptionGrader.number(rx.get("osCyl"));
        BigDecimal seOd = PrescriptionGrader.equivalentSphere(odSph, odCyl);
        BigDecimal seOs = PrescriptionGrader.equivalentSphere(osSph, osCyl);

        if (seOd == null && seOs == null) return Map.of("ok", false, "msg", "处方信息不完整，请联系门店");
        boolean useLeft = seOd == null
                || (seOs != null && seOs.abs().compareTo(seOd.abs()) > 0);
        BigDecimal useSph = useLeft ? osSph : odSph;
        BigDecimal useCyl = useLeft ? osCyl : odCyl;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("spuId", spuId.longValue());
        body.put("sph", useSph);
        body.put("cyl", useCyl);
        body.put("pd", PrescriptionGrader.number(rx.get("pd")));
        body.put("pdOd", PrescriptionGrader.number(rx.get("pdOd")));
        body.put("pdOs", PrescriptionGrader.number(rx.get("pdOs")));

        R<Map<String, Object>> advise;
        try {
            advise = tradeClient.lensAdvise(body);
        } catch (Exception e) {
            return Map.of("ok", false, "msg", "镜片计算服务暂不可用");
        }
        if (advise == null || advise.getCode() != 0 || advise.getData() == null) {
            return Map.of("ok", false, "msg",
                    "镜片计算失败，请核对镜架和处方");
        }

        Map<String, Object> r = advise.getData();
        Object dmin = r.get("dmin");
        String lensType = String.valueOf(r.get("lensType"));
        Object days = r.get("expectDays");

        if (r.get("recommendIndex") == null || days == null || !List.of("STOCK", "CUSTOM").contains(lensType)) {
            return Map.of("ok", false, "msg", "计算结果不完整，请联系门店");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("建议折射率", r.get("recommendIndex"));
        out.put("片型", "STOCK".equals(lensType) ? "库存片（门店可现做）" : "定制片（需发车房）");
        out.put("预计工期", days + " 天");
        out.put("最小镜片直径", dmin == null ? "缺少镜架尺寸，无法计算" : dmin + " mm");
        out.put("依据", dmin == null
                ? "该镜架未录入完整尺寸（镜圈宽 A、框高 B、鼻梁距 DBL），只能给出折射率建议"
                : "折射率按等效球镜分档；直径按镜圈有效直径 + 移心量 + 2mm 加工余量计算");
        out.put("提醒", "以上为配镜建议，不构成医学诊断；最终以门店验配师确认为准。");

        return out;
    }
}
