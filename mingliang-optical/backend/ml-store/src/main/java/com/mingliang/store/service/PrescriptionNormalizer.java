package com.mingliang.store.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 处方符号规范化。
 *
 * 散光（柱镜）存在两套等价写法：正柱镜与负柱镜。同一份处方写成
 * 「+2.00 柱镜、轴位 90」和「−2.00 柱镜、轴位 180」是同一个光学结果。
 *
 * 项目统一采用**负柱镜**存储（行业与设备输出更常见），写入前一律换算，
 * 避免同一库里两种符号混存，导致质控阈值判断、镜片加工参数和统计口径全部失真。
 *
 * 换算规则（主子午线转换）：
 *   S' = S + C
 *   C' = −C
 *   A' = A + 90（A ≤ 90）或 A − 90（A > 90），结果落在 1~180
 */
public final class PrescriptionNormalizer {

    private PrescriptionNormalizer() {
    }

    /**
     * 把单眼处方转成负柱镜写法。柱镜为空、为 0 或已是负值时原样返回。
     */
    public static Eye toNegativeCylinder(BigDecimal sph, BigDecimal cyl, Integer axis) {
        if (cyl == null || cyl.signum() == 0 || cyl.signum() < 0) {
            return new Eye(sph, cyl, axis);
        }
        BigDecimal newSph = sph == null ? cyl : sph.add(cyl);
        BigDecimal newCyl = cyl.negate();
        Integer newAxis = axis == null ? null : (axis <= 90 ? axis + 90 : axis - 90);
        return new Eye(scale(newSph), newCyl, newAxis);
    }

    /**
     * 等效球镜：屈光度的整体量级，用于厚度分档与屈光参差判断。
     * SE = S + C / 2（C 带符号，负柱镜时相当于减去一半散光）。
     */
    public static BigDecimal equivalentSphere(BigDecimal sph, BigDecimal cyl) {
        if (sph == null) {
            return null;
        }
        if (cyl == null) {
            return sph;
        }
        return scale(sph.add(cyl.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP)));
    }

    private static BigDecimal scale(BigDecimal v) {
        return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
    }

    public record Eye(BigDecimal sph, BigDecimal cyl, Integer axis) {
    }
}
