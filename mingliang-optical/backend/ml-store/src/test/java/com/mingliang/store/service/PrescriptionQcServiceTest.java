package com.mingliang.store.service;

import com.mingliang.store.entity.OptometryRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrescriptionQcServiceTest {

    private final PrescriptionQcService service = new PrescriptionQcService();

    @Test
    void normalPrescriptionDoesNotRequireReview() {
        OptometryRecord record = record("-2.00", "-0.50", "-2.25", "-0.75");

        PrescriptionQcService.QcResult result = service.evaluate(record);

        assertEquals("NORMAL", result.riskLevel());
        assertEquals("NOT_REQUIRED", result.reviewStatus());
    }

    @Test
    void highMyopiaTriggersReview() {
        OptometryRecord record = record("-6.00", "-0.50", "-2.00", "-0.25");

        PrescriptionQcService.QcResult result = service.evaluate(record);

        assertEquals("HIGH", result.riskLevel());
        assertEquals("PENDING", result.reviewStatus());
    }

    @Test
    void anisometropiaTriggersReview() {
        OptometryRecord record = record("-4.50", "-0.50", "-1.50", "-0.25");

        PrescriptionQcService.QcResult result = service.evaluate(record);

        assertEquals("HIGH", result.riskLevel());
        assertEquals("PENDING", result.reviewStatus());
    }

    /**
     * 回归：正柱镜写法过去会整条漏判。
     * +2.50 柱镜与 −2.50 柱镜是同一光学结果，必须同样触发高散光。
     */
    @Test
    @DisplayName("正柱镜的高散光不能被漏判")
    void positiveCylinderTriggersHighAstigmatism() {
        OptometryRecord record = record("+0.50", "+2.50", "+0.50", "+2.50");

        PrescriptionQcService.QcResult result = service.evaluate(record);

        assertEquals("HIGH", result.riskLevel());
        assertTrue(result.riskReason().contains("高散光"));
    }

    /**
     * 回归：球镜完全相等时，旧的「只比球镜」实现认为没有参差；
     * 按等效球镜比较，两眼散光差异已构成屈光参差。
     */
    @Test
    @DisplayName("球镜相同但散光差异大，也应判为屈光参差")
    void anisometropiaDetectedByEquivalentSphere() {
        OptometryRecord record = record("-2.00", "-0.50", "-2.00", "-4.50");

        PrescriptionQcService.QcResult result = service.evaluate(record);

        assertEquals("HIGH", result.riskLevel());
        assertTrue(result.riskReason().contains("屈光参差"));
    }

    /**
     * 回归：球镜 −5.00 未达 −6.00 的球镜阈值，但等效球镜 −6.50 已是高度近视。
     */
    @Test
    @DisplayName("等效球镜达 -6.50 应判高度近视，即使球镜只有 -5.00")
    void highMyopiaDetectedByEquivalentSphere() {
        OptometryRecord record = record("-5.00", "-3.00", "-1.00", "-0.50");

        PrescriptionQcService.QcResult result = service.evaluate(record);

        assertEquals("HIGH", result.riskLevel());
        assertTrue(result.riskReason().contains("高度近视"));
    }

    /**
     * B5 回归：老视 ADD 是 40 岁以上人群的常态处方，不应进入强制复核队列，
     * 只作为验配提示返回。否则复核队列会被日常处方淹没，闸门形同虚设。
     */
    @Test
    @DisplayName("只有老视 ADD 时只给验配提示，不进复核队列")
    void presbyopiaProducesFittingFlagNotReview() {
        OptometryRecord record = record("-1.00", "-0.50", "-1.00", "-0.50");
        record.setOdAdd(new BigDecimal("1.50"));
        record.setOsAdd(new BigDecimal("1.50"));

        PrescriptionQcService.QcResult result = service.evaluate(record);

        assertEquals("NORMAL", result.riskLevel());
        assertEquals("NOT_REQUIRED", result.reviewStatus());
        assertTrue(result.fittingFlag() != null && result.fittingFlag().contains("老视"));
    }

    private OptometryRecord record(String odSph, String odCyl, String osSph, String osCyl) {
        OptometryRecord record = new OptometryRecord();
        record.setOdSph(new BigDecimal(odSph));
        record.setOdCyl(new BigDecimal(odCyl));
        record.setOsSph(new BigDecimal(osSph));
        record.setOsCyl(new BigDecimal(osCyl));
        return record;
    }
}
