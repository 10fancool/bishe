package com.mingliang.store.service;

import com.mingliang.store.entity.OptometryRecord;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 处方质控规则。
 * 命中任一高风险规则 → 强制店长复核（验光师不能自己复核自己的处方）。
 *
 * 两处口径说明：
 * 1. 高度近视与屈光参差统一用**等效球镜**判断，而不是只看球镜。
 *    只用球镜会漏掉「球镜相同但散光差异很大」的参差，也会低估 −5.00/−3.00 这类实际已达高度近视的处方。
 * 2. 高散光按柱镜**绝对值**判断。正负柱镜是同一光学结果的两种写法，
 *    若只比较有符号数值，正柱镜处方（+2.50）会整条漏判。
 */
@Service
public class PrescriptionQcService {

    /** 高度近视：等效球镜 ≤ −6.00D */
    private static final BigDecimal HIGH_MYOPIA_SE = new BigDecimal("-6.00");

    /** 高散光：柱镜绝对值 ≥ 2.00D */
    private static final BigDecimal HIGH_ASTIGMATISM = new BigDecimal("2.00");

    /** 屈光参差：双眼等效球镜差 ≥ 2.00D */
    private static final BigDecimal ANISOMETROPIA = new BigDecimal("2.00");

    public QcResult evaluate(OptometryRecord r) {
        List<String> reasons = new ArrayList<>();
        List<String> fittings = new ArrayList<>();

        BigDecimal seOd = PrescriptionNormalizer.equivalentSphere(r.getOdSph(), r.getOdCyl());
        BigDecimal seOs = PrescriptionNormalizer.equivalentSphere(r.getOsSph(), r.getOsCyl());

        if (atMost(seOd, HIGH_MYOPIA_SE) || atMost(seOs, HIGH_MYOPIA_SE)) {
            reasons.add("高度近视（等效球镜 ≤ -6.00D）");
        }
        if (absAtLeast(r.getOdCyl(), HIGH_ASTIGMATISM) || absAtLeast(r.getOsCyl(), HIGH_ASTIGMATISM)) {
            reasons.add("高散光（柱镜绝对值 ≥ 2.00D）");
        }
        if (seOd != null && seOs != null
                && seOd.subtract(seOs).abs().compareTo(ANISOMETROPIA) >= 0) {
            reasons.add("屈光参差（双眼等效球镜差 ≥ 2.00D）");
        }

        // 老视/渐进多焦点属于「验配复杂度」，不属于「患者风险」。
        // 40 岁以上几乎人人需要 ADD，若一律强制店长复核，复核队列会被日常处方淹没。
        if (r.getOdAdd() != null || r.getOsAdd() != null) {
            fittings.add("老视/渐进多焦点：验配需确认瞳高与前倾角");
        }

        String fitting = fittings.isEmpty() ? null : String.join("、", fittings);
        if (reasons.isEmpty()) {
            return new QcResult("NORMAL", null, "NOT_REQUIRED", fitting);
        }
        return new QcResult("HIGH", String.join("、", reasons), "PENDING", fitting);
    }

    private boolean atMost(BigDecimal value, BigDecimal threshold) {
        return value != null && value.compareTo(threshold) <= 0;
    }

    private boolean absAtLeast(BigDecimal value, BigDecimal threshold) {
        return value != null && value.abs().compareTo(threshold) >= 0;
    }

    /**
     * @param riskLevel     NORMAL / HIGH，只表示患者风险，决定是否需要店长复核
     * @param riskReason    命中高风险规则的原因
     * @param reviewStatus  NOT_REQUIRED / PENDING
     * @param fittingFlag   验配提示，不影响审批流转
     */
    public record QcResult(String riskLevel, String riskReason, String reviewStatus, String fittingFlag) {
    }
}
