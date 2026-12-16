package com.mingliang.store.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PrescriptionNormalizerTest {

    /** +2.00 柱镜、轴 90  ⇄  −2.00 柱镜、轴 180，且球镜加上柱镜量 */
    @Test
    @DisplayName("正柱镜转负柱镜：球镜相加、轴位翻转 90")
    void convertsPositiveCylinder() {
        PrescriptionNormalizer.Eye eye = PrescriptionNormalizer.toNegativeCylinder(
                new BigDecimal("0.50"), new BigDecimal("2.00"), 90);

        assertEquals(new BigDecimal("2.50"), eye.sph());
        assertEquals(new BigDecimal("-2.00"), eye.cyl());
        assertEquals(180, eye.axis());
    }

    /** 轴位大于 90 时减 90，避免出现 180 以外的非法值 */
    @Test
    @DisplayName("轴位大于 90 时减 90")
    void flipsAxisAboveNinety() {
        PrescriptionNormalizer.Eye eye = PrescriptionNormalizer.toNegativeCylinder(
                new BigDecimal("-1.00"), new BigDecimal("1.50"), 170);

        assertEquals(new BigDecimal("0.50"), eye.sph());
        assertEquals(new BigDecimal("-1.50"), eye.cyl());
        assertEquals(80, eye.axis());
    }

    /** 已是负柱镜的处方不应被再次改动 */
    @Test
    @DisplayName("负柱镜原样保留")
    void keepsNegativeCylinderUnchanged() {
        PrescriptionNormalizer.Eye eye = PrescriptionNormalizer.toNegativeCylinder(
                new BigDecimal("-3.00"), new BigDecimal("-1.25"), 175);

        assertEquals(new BigDecimal("-3.00"), eye.sph());
        assertEquals(new BigDecimal("-1.25"), eye.cyl());
        assertEquals(175, eye.axis());
    }

    /** 无散光时柱镜为 0，球镜与轴位不动 */
    @Test
    @DisplayName("柱镜为 0 时不换算")
    void keepsZeroCylinderUnchanged() {
        PrescriptionNormalizer.Eye eye = PrescriptionNormalizer.toNegativeCylinder(
                new BigDecimal("-2.00"), BigDecimal.ZERO, null);

        assertEquals(new BigDecimal("-2.00"), eye.sph());
        assertEquals(0, eye.cyl().compareTo(BigDecimal.ZERO));
        assertNull(eye.axis());
    }

    /** 等效球镜：−4.00/−2.00 → −5.00 */
    @Test
    @DisplayName("等效球镜按球镜加半个柱镜计算")
    void computesEquivalentSphere() {
        assertEquals(new BigDecimal("-5.00"),
                PrescriptionNormalizer.equivalentSphere(new BigDecimal("-4.00"), new BigDecimal("-2.00")));
        assertEquals(new BigDecimal("-4.13"),
                PrescriptionNormalizer.equivalentSphere(new BigDecimal("-3.50"), new BigDecimal("-1.25")));
    }
}
