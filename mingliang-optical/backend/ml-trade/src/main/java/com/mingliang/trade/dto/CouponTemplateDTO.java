package com.mingliang.trade.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CouponTemplateDTO(
        @NotBlank @Size(max = 100) String name,
        @NotBlank String type,
        @NotNull @DecimalMin("0.00") BigDecimal thresholdAmount,
        @NotNull @DecimalMin("0.01") BigDecimal discountValue,
        @DecimalMin("0.01") BigDecimal maxDiscount,
        @NotNull LocalDateTime validFrom,
        @NotNull LocalDateTime validTo,
        @NotNull @Min(1) @Max(100000) Integer totalCount,
        @NotNull @Min(1) @Max(10) Integer perMemberLimit
) {
}
