package com.mingliang.trade.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LensCalculatorTest {

    /**
     * A=52, B=42, DBL=18, PD=64
     * ED = √(52² + 42²) = 66.8；GCD = 70；|GCD−PD| = 6
     * MBS = 66.8 + 6 + 2 = 74.8 ≤ 75 → 库存片
     */
    @Test
    @DisplayName("按有效直径计算最小镜片直径")
    void computesMinimumDiameterWithEd() {
        LensCalculator.Result r = LensCalculator.advise(52, 18, 42,
                new BigDecimal("-3.50"), new BigDecimal("-1.25"), new BigDecimal("64"));
        assertEquals(74.8, r.dmin(), 0.05);
        assertEquals("1.60", r.recommendIndex());
        assertEquals("STOCK", r.lensType());
        assertEquals(3, r.expectDays());
    }

    /** A=54, B=40, DBL=17, PD=70 → ED=67.2, |GCD−PD|=1, MBS=70.2 */
    @Test
    @DisplayName("瞳距与几何中心接近时直径需求更小")
    void computesMinimumDiameterWidePd() {
        LensCalculator.Result r = LensCalculator.advise(54, 17, 40,
                new BigDecimal("-2.00"), new BigDecimal("-0.50"), new BigDecimal("70"));
        assertEquals(70.2, r.dmin(), 0.05);
        assertEquals("1.56", r.recommendIndex());
        assertEquals("STOCK", r.lensType());
    }

    /**
     * 关键回归：方框的 ED 明显大于 A。
     * 若仍用 A 计算，结果会是 52+6+2=60；正确值 76.8 远大于它。
     */
    @Test
    @DisplayName("方形框必须按 ED 而非镜圈宽度计算，否则会低估直径")
    void usesEffectiveDiameterNotFrameWidth() {
        LensCalculator.Result r = LensCalculator.advise(52, 18, 45,
                new BigDecimal("-1.00"), BigDecimal.ZERO, new BigDecimal("64"));
        assertEquals(76.8, r.dmin(), 0.05);
        assertTrue(r.dmin() > 52 + 6 + 2,
                "若 dmin 退化为 A + 移心，说明仍在用镜圈宽度而非有效直径");
        assertEquals("CUSTOM", r.lensType());
    }

    /** 等效球镜 7.00D → 1.67；超出库存片光度区间则走定制 */
    @Test
    @DisplayName("高屈光度需高折射率并转定制片")
    void recommendsHighIndexForHighMyopia() {
        LensCalculator.Result r = LensCalculator.advise(52, 18, 42,
                new BigDecimal("-6.50"), new BigDecimal("-1.00"), new BigDecimal("64"));
        assertEquals("1.67", r.recommendIndex());
        assertEquals("CUSTOM", r.lensType());
        assertEquals(7, r.expectDays());
    }

    /**
     * 关键回归：−4.00/−2.00 的等效球镜是 −5.00，应按 5.00D 档位给 1.60；
     * 再往上（>5.00）才轮到 1.67。旧实现只取球镜 4.00，柱镜完全不参与分档。
     * 这里断言柱镜确实把档位从 1.56 拉到了 1.60。
     */
    @Test
    @DisplayName("折射率按等效球镜分档，柱镜不能忽略")
    void indexUsesEquivalentSphere() {
        LensCalculator.Result r = LensCalculator.advise(null, null, null,
                new BigDecimal("-4.00"), new BigDecimal("-2.00"), null);
        assertEquals("1.60", r.recommendIndex());

        LensCalculator.Result heavier = LensCalculator.advise(null, null, null,
                new BigDecimal("-4.00"), new BigDecimal("-4.00"), null);
        assertEquals("1.67", heavier.recommendIndex());
    }

    /** 缺框高无法得到 ED，必须返回空而不是按 A 硬算 */
    @Test
    @DisplayName("缺框高时不给出直径，避免低估导致崩边")
    void refusesDiameterWithoutFrameHeight() {
        LensCalculator.Result r = LensCalculator.advise(52, 18, null,
                new BigDecimal("-3.00"), BigDecimal.ZERO, new BigDecimal("64"));
        assertNull(r.dmin());
        assertTrue(r.reasons().stream().anyMatch(s -> s.contains("框高")));
    }

    /**
     * B7 回归：单眼瞳距不对称时，移心量按每只眼单独计算，毛坯直径取较大值。
     * A=52,B=42,DBL=18 → ED=66.8, GCD=70, GCD/2=35
     * 右眼 33 → 66.8+2×2+2=72.8；左眼 31 → 66.8+2×4+2=76.8 → 取 76.8
     */
    @Test
    @DisplayName("单眼瞳距不对称时按较大值取毛坯直径")
    void usesLargerDiameterForAsymmetricMonocularPd() {
        LensCalculator.Result r = LensCalculator.advise(52, 18, 42,
                new BigDecimal("-3.00"), BigDecimal.ZERO, new BigDecimal("64"),
                new BigDecimal("33"), new BigDecimal("31"));

        assertEquals(76.8, r.dmin(), 0.05);
        assertEquals("CUSTOM", r.lensType());
        assertTrue(r.reasons().stream().anyMatch(s -> s.contains("单眼瞳距")));
    }

    /** 完全缺镜架几何时仍能给出折射率建议 */
    @Test
    @DisplayName("缺镜架尺寸时只给折射率建议")
    void worksWithoutFrameGeometry() {
        LensCalculator.Result r = LensCalculator.advise(null, null, null,
                new BigDecimal("-4.00"), BigDecimal.ZERO, null);
        assertNull(r.dmin());
        assertEquals("1.60", r.recommendIndex());
    }
}
