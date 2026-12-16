package com.mingliang.trade.dto;

import java.math.BigDecimal;

/**
 * 镜片选型入参。
 *
 * 镜架尺寸优先取 spuId 对应的 SPU（A、DBL、框高 B）；
 * 若显式传了 frameWidthA / frameBridgeDbl / frameHeightB，则以传入值为准，
 * 便于店员临时测量后直接试算。
 */
public record LensAdviseDTO(
        Long spuId,
        Integer frameWidthA,
        Integer frameBridgeDbl,
        Integer frameHeightB,
        BigDecimal sph,
        BigDecimal cyl,
        BigDecimal pd,
        /** 单眼瞳距（优先使用，加工依据）；缺省时按 pd 对称处理 */
        BigDecimal pdOd,
        BigDecimal pdOs
) {
}
