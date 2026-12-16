package com.mingliang.store.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 验光单入参。OD = 右眼，OS = 左眼。
 */
public record OptometryDTO(
        Long draftId,
        Integer version,
        @NotNull(message = "会员不能为空") Long memberId,
        Long storeId,
        Long optometristId,
        @NotNull(message = "验光日期不能为空") LocalDate examDate,

        BigDecimal odSph, BigDecimal odCyl, Integer odAxis, BigDecimal odAdd, String odVa,
        BigDecimal osSph, BigDecimal osCyl, Integer osAxis, BigDecimal osAdd, String osVa,

        BigDecimal pd, BigDecimal pdOd, BigDecimal pdOs, BigDecimal phOd, BigDecimal phOs,
        BigDecimal iopOd, BigDecimal iopOs,

        /** 处方失效日期；不传则按验光日 +12 个月自动计算 */
        LocalDate validUntil,

        String examType,
        String remark
) {
}
