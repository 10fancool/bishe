package com.mingliang.trade.controller;

import com.mingliang.common.result.R;
import com.mingliang.trade.dto.LensAdviseDTO;
import com.mingliang.trade.entity.ProductSpu;
import com.mingliang.trade.mapper.ProductSpuMapper;
import com.mingliang.trade.service.LensCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 镜片选型建议：纯计算接口，不查库存、不写库。
 */
@RestController
@RequestMapping("/trade/lens")
@RequiredArgsConstructor
public class LensController {

    private final ProductSpuMapper spuMapper;

    @PostMapping("/advise")
    public R<LensCalculator.Result> advise(@RequestBody LensAdviseDTO dto) {
        Integer a = dto.frameWidthA();
        Integer dbl = dto.frameBridgeDbl();
        Integer b = dto.frameHeightB();

        // 未手工录入尺寸时，从镜架 SPU 取（SPU 上存 A、DBL、框高 B）
        if (dto.spuId() != null && (a == null || dbl == null || b == null)) {
            ProductSpu spu = spuMapper.selectById(dto.spuId());
            if (spu != null) {
                a = a != null ? a : spu.getFrameWidthA();
                dbl = dbl != null ? dbl : spu.getFrameBridgeDbl();
                b = b != null ? b : spu.getFrameHeightB();
            }
        }
        return R.ok(LensCalculator.advise(a, dbl, b, dto.sph(), dto.cyl(), dto.pd(),
                dto.pdOd(), dto.pdOs()));
    }
}
