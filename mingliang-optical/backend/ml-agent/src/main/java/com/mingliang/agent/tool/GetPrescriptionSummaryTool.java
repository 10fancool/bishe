package com.mingliang.agent.tool;

import com.mingliang.agent.client.StoreClient;
import com.mingliang.agent.service.PrescriptionGrader;
import com.mingliang.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 处方摘要工具。
 *
 * 刻意不返回球镜、柱镜、瞳距的具体数值——只返回"中度近视、高度散光、有老视"这类档位。
 * 需求 NFR-PRI-01 要求验光原始参数不进入模型上下文，第三方模型服务尤其不能拿到。
 * 具体数值留在 LensCalculator 所在的业务服务里参与计算。
 */
@Component
@RequiredArgsConstructor
public class GetPrescriptionSummaryTool implements AgentTool {

    private final StoreClient storeClient;

    @Override
    public String name() {
        return "get_prescription_summary";
    }

    @Override
    public String description() {
        return "读取顾客本人的验光处方摘要，返回屈光程度档位、散光程度档位、是否有老视、复核状态与处方有效期。"
                + "不返回具体度数。用户问『我的处方怎么样』『我适合配什么镜片』时先调用本工具。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("recordId", Map.of(
                "type", "integer",
                "description", "验光单编号；不填则自动取该会员最近一次已提交的记录"));
    }

    @Override
    public Object invoke(Map<String, Object> args) {
        R<Map<String, Object>> resp;
        try {
            BigDecimal recordId = PrescriptionGrader.number(args.get("recordId"));
            resp = recordId == null
                    ? storeClient.latestOptometry()
                    : storeClient.optometry(recordId.longValue());
        } catch (Exception e) {
            return Map.of("ok", false, "msg", "暂时无法读取验光记录");
        }
        if (resp == null || resp.getCode() != 0 || resp.getData() == null) {
            return Map.of("ok", false, "msg",
                    "暂无可查看的验光报告，请核对记录或联系门店");
        }

        Map<String, Object> rx = resp.getData();
        if (!AgentTool.sameMember(args, rx) || "DRAFT".equals(rx.get("formStatus"))) {
            return Map.of("ok", false, "msg", "暂无可查看的验光报告");
        }
        BigDecimal odSph = PrescriptionGrader.number(rx.get("odSph"));
        BigDecimal odCyl = PrescriptionGrader.number(rx.get("odCyl"));
        BigDecimal osSph = PrescriptionGrader.number(rx.get("osSph"));
        BigDecimal osCyl = PrescriptionGrader.number(rx.get("osCyl"));

        BigDecimal seOd = PrescriptionGrader.equivalentSphere(odSph, odCyl);
        BigDecimal seOs = PrescriptionGrader.equivalentSphere(osSph, osCyl);
        BigDecimal seMax = maxAbs(seOd, seOs);
        BigDecimal cylMax = maxAbs(odCyl, osCyl);

        boolean hasAdd = rx.get("odAdd") != null || rx.get("osAdd") != null;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("验光日期", str(rx.get("examDate")));
        out.put("处方有效期", str(rx.get("validUntil")));
        out.put("屈光程度", PrescriptionGrader.gradeRefraction(seMax));
        out.put("散光程度", PrescriptionGrader.gradeAstigmatism(cylMax));
        out.put("是否老视", hasAdd ? "是，需要加光（ADD）" : "否");
        out.put("复核状态", reviewText(str(rx.get("reviewStatus"))));
        String restriction = PrescriptionGrader.restriction(rx);
        if (restriction != null) out.put("使用限制", restriction);
        out.put("说明", "以上为档位描述，具体度数属于敏感健康信息，不在对话中展示。");
        return out;
    }

    private BigDecimal maxAbs(BigDecimal a, BigDecimal b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.abs().compareTo(b.abs()) >= 0 ? a : b;
    }

    private String reviewText(String status) {
        return switch (status) {
            case "APPROVED" -> "已复核通过";
            case "PENDING" -> "等待店长复核，暂不能下单";
            case "REJECTED" -> "已被驳回，需要重新验光";
            case "NOT_REQUIRED" -> "无需复核";
            default -> "未知";
        };
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
