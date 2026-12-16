package com.mingliang.store.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

/**
 * 批量生成号源。日期区间 + 时段模板。
 */
public record SlotBatchDTO(
        @NotNull(message = "门店不能为空") Long storeId,
        @NotNull(message = "验光师不能为空") Long optometristId,
        @NotNull(message = "开始日期不能为空") LocalDate dateFrom,
        @NotNull(message = "结束日期不能为空") LocalDate dateTo,
        @NotEmpty(message = "时段模板不能为空") @Valid List<@NotNull Template> templates
) {
    public record Template(
            @NotNull(message = "开始时间不能为空") String startTime,
            @NotNull(message = "结束时间不能为空") String endTime,
            @Min(1) Integer capacity
    ) {
    }
}
