package com.mingliang.trade.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 镜片选型计算。
 *
 * 公式（论文 4.x 可直接引用）：
 *   GCD（镜架几何中心距） = A（镜圈宽度） + DBL（鼻梁距）
 *   有效直径 ED          ≈ √(A² + B²)，B 为框高；ED 是镜圈最长对角，不是镜圈宽度
 *   单眼移心量           = |GCD/2 − PD(单眼)|
 *   最小镜片直径 MBS     = ED + 2 × 单眼移心量 + 2mm（加工余量，总共 2mm）
 *                          两眼分别计算，毛坯直径取较大值
 *
 * 为什么必须用 ED 而不是 A：
 *   镜片毛坯要同时覆盖镜圈形状和移心后的光学中心。方形/多边形镜圈的对角明显长于宽度，
 *   用 A 计算会系统性低估 6–10mm，实际加工时边缘不够、崩边或装不进框。
 *
 * 折射率建议按「等效球镜」分档：SE = |SPH| + |CYL| / 2。
 *   只看球镜会低估厚度——例如 −4.00/−2.00 在最陡子午线方向实际是 −6.00D 的量级。
 *   分档阈值属于行业经验值，不是医学结论。
 */
public final class LensCalculator {

    /** 镜圈边缘加工余量（总计），行业惯例 2mm */
    private static final int MACHINING_MARGIN = 2;

    /** 门店常备库存片毛坯直径上限；超过则需车房定制 */
    private static final int STOCK_MAX_DIAMETER = 75;

    /** 库存片覆盖的光度区间（等效球镜） */
    private static final BigDecimal STOCK_MAX_SE = new BigDecimal("6.00");
    private static final BigDecimal STOCK_MAX_CYL = new BigDecimal("2.00");

    private LensCalculator() {
    }

    /**
     * @param frameWidthA   镜圈宽度 A(mm)，可空
     * @param frameBridgeDbl 鼻梁距 DBL(mm)，可空
     * @param frameHeightB  框高 B(mm)，可空；缺 B 则无法给出可靠直径
     * @param sph           球镜（D）
     * @param cyl           柱镜（D），正负均可，内部取绝对值
     * @param pd            瞳距(mm)
     */
    public static Result advise(Integer frameWidthA, Integer frameBridgeDbl, Integer frameHeightB,
                                BigDecimal sph, BigDecimal cyl, BigDecimal pd) {
        return advise(frameWidthA, frameBridgeDbl, frameHeightB, sph, cyl, pd, null, null);
    }

    /**
     * 完整签名：同时接受双眼瞳距与单眼瞳距。
     * 优先使用单眼瞳距（加工依据）；两眼不对称时毛坯直径取较大值。
     */
    public static Result advise(Integer frameWidthA, Integer frameBridgeDbl, Integer frameHeightB,
                                BigDecimal sph, BigDecimal cyl, BigDecimal pd,
                                BigDecimal pdOd, BigDecimal pdOs) {
        List<String> reasons = new ArrayList<>();

        BigDecimal sphere = sph == null ? BigDecimal.ZERO : sph.abs();
        BigDecimal cylinder = cyl == null ? BigDecimal.ZERO : cyl.abs();

        // 等效球镜：柱镜按一半折算到球镜，用于厚度分档
        BigDecimal se = sphere.add(cylinder.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP));

        // 1. 折射率建议
        String index;
        if (se.compareTo(new BigDecimal("3.00")) <= 0) {
            index = "1.56";
            reasons.add("等效球镜 " + plain(se) + "D（" + plain(sphere) + "D 球镜 + "
                    + plain(cylinder) + "D 柱镜），1.56 即可满足厚度需求");
        } else if (se.compareTo(new BigDecimal("5.00")) <= 0) {
            index = "1.60";
            reasons.add("等效球镜 " + plain(se) + "D，建议 1.60 以控制边缘厚度");
        } else if (se.compareTo(new BigDecimal("8.00")) <= 0) {
            index = "1.67";
            reasons.add("等效球镜 " + plain(se) + "D，建议 1.67");
        } else {
            index = "1.74";
            reasons.add("等效球镜 " + plain(se) + "D，建议 1.74 高折射率");
        }

        if (cylinder.compareTo(new BigDecimal("2.00")) >= 0) {
            reasons.add("散光 " + plain(cylinder) + "D，加工时需注意轴位方向的最小边缘厚度");
        }

        // 2. 最小镜片直径
        Double dmin = null;
        Double ed = null;
        if (frameWidthA != null && frameBridgeDbl != null && frameHeightB != null) {
            int gcd = frameWidthA + frameBridgeDbl;
            // 矩形近似：ED 取镜圈对角，明显长于 A
            ed = Math.sqrt((double) frameWidthA * frameWidthA + (double) frameHeightB * frameHeightB);
            ed = round1(ed);

            if (pdOd != null && pdOs != null) {
                // 单眼瞳距是加工依据：两眼各自算移心量，毛坯直径取两眼较大值
                double dOd = round1(ed + 2 * Math.abs(gcd / 2.0 - pdOd.doubleValue()) + MACHINING_MARGIN);
                double dOs = round1(ed + 2 * Math.abs(gcd / 2.0 - pdOs.doubleValue()) + MACHINING_MARGIN);
                dmin = Math.max(dOd, dOs);
                reasons.add(String.format(
                        "镜架 A=%d、B=%d、DBL=%d → ED≈%.1fmm、GCD=%dmm；单眼瞳距 R %s / L %s mm，"
                                + "移心量 R %.1f / L %.1f mm；最小镜片直径取两眼较大值 %.1fmm",
                        frameWidthA, frameHeightB, frameBridgeDbl, ed, gcd,
                        plain(pdOd), plain(pdOs),
                        Math.abs(gcd / 2.0 - pdOd.doubleValue()),
                        Math.abs(gcd / 2.0 - pdOs.doubleValue()), dmin));
            } else if (pd != null) {
                double shift = Math.abs(gcd - pd.doubleValue()) / 2.0;
                dmin = round1(ed + Math.abs(gcd - pd.doubleValue()) + MACHINING_MARGIN);
                reasons.add(String.format(
                        "镜架 A=%d、B=%d、DBL=%d → ED≈%.1fmm、GCD=%dmm；瞳距 %smm（按双眼对称处理），"
                                + "单眼移心 %.1fmm；最小镜片直径 = ED %.1f + 移心总量 %d + 加工余量 %d = %.1fmm",
                        frameWidthA, frameHeightB, frameBridgeDbl, ed, gcd,
                        plain(pd), shift, ed, Math.abs(gcd - pd.intValue()), MACHINING_MARGIN, dmin));
            } else {
                reasons.add(String.format(
                        "镜架 A=%d、B=%d、DBL=%d → ED≈%.1fmm、GCD=%dmm，但缺少瞳距，无法计算移心量与最小直径",
                        frameWidthA, frameHeightB, frameBridgeDbl, ed, gcd));
            }
        } else {
            reasons.add("缺少镜架 A / DBL / 框高 B，无法计算最小镜片直径"
                    + "（仅凭镜圈宽度会低估直径，必须用包含框高的有效直径 ED）");
        }

        // 3. 库存片 / 定制片判定
        boolean geometryOk = dmin != null && dmin <= STOCK_MAX_DIAMETER;
        boolean powerOk = se.compareTo(STOCK_MAX_SE) <= 0 && cylinder.compareTo(STOCK_MAX_CYL) < 0;
        boolean stock = geometryOk && powerOk;

        String lensType = stock ? "STOCK" : "CUSTOM";
        int days = stock ? 3 : 7;
        if (stock) {
            reasons.add("直径 " + Math.round(dmin) + "mm ≤ 库存片上限 " + STOCK_MAX_DIAMETER
                    + "mm 且光度在常规区间，可走库存片，约 3 天");
        } else if (!geometryOk && powerOk) {
            reasons.add("直径需求超出库存片 " + STOCK_MAX_DIAMETER + "mm 毛坯，需发车房定制，约 7 天");
        } else if (geometryOk) {
            reasons.add("光度超出库存片常规区间（等效球镜 ≤ " + plain(STOCK_MAX_SE)
                    + "D 且散光 < " + plain(STOCK_MAX_CYL) + "D），需车房定制，约 7 天");
        } else {
            reasons.add("直径与光度均超出库存片范围，需发车房定制，约 7 天");
        }

        return new Result(dmin, index, lensType, days, reasons);
    }

    /** 保留 1 位小数，避免 74.90000000001 这种值出现在建议文案里 */
    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    public record Result(Double dmin, String recommendIndex, String lensType, int expectDays, List<String> reasons) {
    }
}
