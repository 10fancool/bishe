package com.mingliang.agent.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * 处方档位换算：把屈光度翻译成"轻度/中度/高度"这类档位，
 * 让模型能描述"你的度数偏高"而不必接触具体数值。
 *
 * 这是本模块数据最小化的关键：原始屈光度只存在于服务内部，
 * 进入模型上下文的只有档位标签。
 */
public final class PrescriptionGrader {

    private PrescriptionGrader() {
    }

    /** 历史记录仍可查看档位，只有可用于交易的记录才参与镜片计算。 */
    public static String restriction(Map<String, Object> rx) {
        if (Boolean.TRUE.equals(rx.get("superseded"))) return "处方已有更正版本，请选择最新处方";
        if ("DRAFT".equals(rx.get("formStatus"))) return "处方尚未提交";
        String until = String.valueOf(rx.getOrDefault("validUntil", ""));
        if (rx.get("validUntil") != null && !until.isBlank()) {
            try {
                if (LocalDate.parse(until).isBefore(LocalDate.now(ZoneId.of("Asia/Shanghai")))) {
                    return "处方已过期，请重新验光";
                }
            } catch (DateTimeParseException e) {
                return "处方有效期异常，请联系门店";
            }
        }
        if (rx.get("reviewStatus") == null) return null;
        return switch (rx.get("reviewStatus").toString()) {
            case "APPROVED", "NOT_REQUIRED" -> null;
            case "PENDING" -> "处方尚在复核中，请等待复核通过";
            case "REJECTED" -> "处方已被驳回，请联系门店";
            default -> "处方复核状态异常，请联系门店";
        };
    }

    /** 等效球镜：SE = SPH + CYL/2，负柱镜时相当于减去一半散光 */
    public static BigDecimal equivalentSphere(BigDecimal sph, BigDecimal cyl) {
        if (sph == null) {
            return null;
        }
        BigDecimal c = cyl == null ? BigDecimal.ZERO : cyl;
        return sph.add(c.divide(BigDecimal.valueOf(2), 2, java.math.RoundingMode.HALF_UP));
    }

    /** 近视程度：按 |SE| 分档，语序为「高度近视」而不是「近视高度」 */
    public static String gradeRefraction(BigDecimal se) {
        if (se == null) {
            return "未知";
        }
        BigDecimal abs = se.abs();
        String level = abs.compareTo(new BigDecimal("3.00")) < 0 ? "轻度"
                : abs.compareTo(new BigDecimal("6.00")) < 0 ? "中度" : "高度";
        return level + (se.signum() < 0 ? "近视" : "远视");
    }

    /** 散光程度：按柱镜绝对值分档 */
    public static String gradeAstigmatism(BigDecimal cyl) {
        if (cyl == null || cyl.abs().compareTo(new BigDecimal("0.25")) < 0) {
            return "无明显散光";
        }
        BigDecimal abs = cyl.abs();
        if (abs.compareTo(new BigDecimal("1.00")) < 0) {
            return "轻度散光";
        }
        if (abs.compareTo(new BigDecimal("2.00")) < 0) {
            return "中度散光";
        }
        return "高度散光";
    }

    /** 从 Feign 返回的 Map 里安全取数（可能是 Double / Integer / BigDecimal） */
    public static BigDecimal number(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(raw));
        } catch (Exception e) {
            return null;
        }
    }
}
