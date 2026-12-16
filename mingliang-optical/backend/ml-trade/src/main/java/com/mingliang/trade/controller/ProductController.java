package com.mingliang.trade.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.trade.dto.ProductSkuDTO;
import com.mingliang.trade.dto.ProductSpuDTO;
import com.mingliang.trade.entity.ProductSku;
import com.mingliang.trade.entity.ProductSpu;
import com.mingliang.trade.mapper.ProductSkuMapper;
import com.mingliang.trade.mapper.ProductSpuMapper;
import com.mingliang.trade.service.ProductService;
import com.mingliang.trade.service.ProductImageService;
import com.mingliang.trade.vo.ProductVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/trade/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductSpuMapper spuMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductService productService;
    private final ProductImageService imageService;

    /**
     * @param includeOffline 后台管理传 true，可看到已下架商品；顾客端不传，只看在售
     */
    @GetMapping
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> list(@RequestParam(required = false) String category,
                     @RequestParam(required = false, defaultValue = "false") boolean includeOffline,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        var query = Wrappers.<ProductSpu>lambdaQuery()
                .eq(!includeOffline, ProductSpu::getStatus, 1)
                .eq(category != null && !category.isBlank(), ProductSpu::getCategory, category)
                .orderByAsc(ProductSpu::getId);

        if (page != null) {
            Page<ProductSpu> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
            Page<ProductSpu> result = spuMapper.selectPage(p, query);
            return R.ok(PageResult.of(result.getTotal(), result.getRecords().stream()
                    .map(spu -> new ProductVO(spu, skusOf(spu.getId(), includeOffline)))
                    .toList()));
        }

        return R.ok(spuMapper.selectList(query).stream()
                .map(spu -> new ProductVO(spu, skusOf(spu.getId(), includeOffline)))
                .toList());
    }

    @GetMapping("/{spuId}/skus")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<ProductSku>> skus(@PathVariable Long spuId,
                                    @RequestParam(required = false, defaultValue = "false") boolean includeOffline) {
        return R.ok(skusOf(spuId, includeOffline));
    }

    /** 商品详情，顾客端商品详情页用 */
    @GetMapping("/{id}")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<ProductVO> detail(@PathVariable Long id) {
        ProductSpu spu = spuMapper.selectById(id);
        if (spu == null) {
            return R.fail(404, "商品不存在");
        }
        return R.ok(new ProductVO(spu, skusOf(id, false)));
    }

    // ---------------- 后台维护 ----------------

    @PostMapping("/image")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<String> uploadImage(@org.springframework.web.bind.annotation.RequestPart("file")
                                 MultipartFile file) {
        return R.ok(imageService.store(file));
    }

    @PostMapping
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<ProductSpu> createSpu(@Valid @RequestBody ProductSpuDTO dto) {
        return R.ok(productService.createSpu(dto));
    }

    @PutMapping("/{id}")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<ProductSpu> updateSpu(@PathVariable Long id, @Valid @RequestBody ProductSpuDTO dto) {
        return R.ok(productService.updateSpu(id, dto));
    }

    @PostMapping("/{spuId}/skus")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<ProductSku> createSku(@PathVariable Long spuId, @Valid @RequestBody ProductSkuDTO dto) {
        if (!spuId.equals(dto.spuId())) {
            return R.fail(400, "路径中的 SPU 与请求体不一致");
        }
        return R.ok(productService.createSku(dto));
    }

    @PutMapping("/skus/{id}")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<ProductSku> updateSku(@PathVariable Long id, @Valid @RequestBody ProductSkuDTO dto) {
        return R.ok(productService.updateSku(id, dto));
    }

    @PostMapping("/{id}/status")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<Void> toggleSpu(@PathVariable Long id, @RequestParam Integer value) {
        productService.toggleSpu(id, value);
        return R.ok();
    }

    @PostMapping("/skus/{id}/status")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<Void> toggleSku(@PathVariable Long id, @RequestParam Integer value) {
        productService.toggleSku(id, value);
        return R.ok();
    }

    private List<ProductSku> skusOf(Long spuId, boolean includeOffline) {
        return skuMapper.selectList(Wrappers.<ProductSku>lambdaQuery()
                .eq(ProductSku::getSpuId, spuId)
                .eq(!includeOffline, ProductSku::getStatus, 1));
    }
}
