package com.mingliang.store.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 门店新增/编辑入参。
 */
public record StoreDTO(
        @NotBlank(message = "门店名称不能为空") @Size(max = 128, message = "门店名称不能超过 128 字")
        String name,
        @Size(max = 64, message = "城市不能超过 64 字") String city,
        @Size(max = 255, message = "地址不能超过 255 字") String address,
        @Size(max = 32, message = "电话不能超过 32 字") String phone,
        @Size(max = 64, message = "营业时间不能超过 64 字") String businessHours,
        BigDecimal longitude,
        BigDecimal latitude,
        Integer status
) {
}
