package com.mingliang.trade.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateOrderDTO(
        @NotNull(message = "门店不能为空") Long storeId,
        @NotNull(message = "会员不能为空") Long memberId,
        /** 绑定的处方 ID，必须是该会员本人的处方 */
        Long prescriptionId,
        /** STOCK 库存片 / CUSTOM 定制片 */
        @Pattern(regexp = "STOCK|CUSTOM|") String lensType,
        /** STORE 到店自取 / EXPRESS 快递 */
        @Pattern(regexp = "STORE|EXPRESS|") String pickupType,
        /** 前端生成的请求号，用于挡重复提交；为空则不做幂等 */
        @Size(max=64) String requestId,
        /** 员工代客下单时的委托依据；顾客本人办理可为空 */
        @Size(max = 200) String delegationReason,
        /** 会员持有的优惠券 ID；为空表示不使用 */
        Long memberCouponId,
        /** 使用的积分，100 积分抵 1 元，最多抵扣订单金额的 20% */
        Integer pointsToUse,
        @Size(max = 255) String remark,
        @NotEmpty(message = "订单明细不能为空") @Valid List<@NotNull Item> items
) {
    public record Item(
            @NotNull(message = "skuId 不能为空") Long skuId,
            @NotNull @Min(value = 1, message = "数量必须大于 0") Integer qty
    ) {
    }
}
