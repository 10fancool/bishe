package com.mingliang.trade.controller;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.common.exception.BizException;
import com.mingliang.trade.client.InventoryClient;
import com.mingliang.trade.dto.StockStateItem;
import com.mingliang.trade.dto.StockStateRequest;
import com.mingliang.trade.entity.ProductSku;
import com.mingliang.trade.entity.ProductSpu;
import com.mingliang.trade.mapper.ProductSkuMapper;
import com.mingliang.trade.mapper.ProductSpuMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 游客态商品浏览：未登录也能看镜架与镜片。
 *
 * 只返回上架商品与库存三态（有货/紧张/缺货），不返回库存数量，
 * 也不返回任何会员、订单、处方信息。
 */
@Slf4j
@RestController
@RequestMapping("/trade/public")
@RequiredArgsConstructor
public class PublicProductController {

    private final ProductSpuMapper spuMapper;
    private final ProductSkuMapper skuMapper;
    private final InventoryClient inventoryClient;

    @GetMapping("/products")
    public R<?> products(
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        var query = Wrappers.<ProductSpu>lambdaQuery()
                .eq(ProductSpu::getStatus, 1);
        if (category != null && !category.isBlank()) {
            query.eq(ProductSpu::getCategory, category.trim().toUpperCase());
        }
        if (keyword != null && !keyword.isBlank()) {
            query.like(ProductSpu::getName, keyword.trim());
        }
        query.orderByAsc(ProductSpu::getId);

        List<ProductSpu> spus;
        Long total = null;
        if (page != null) {
            Page<ProductSpu> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
            Page<ProductSpu> result = spuMapper.selectPage(p, query);
            spus = result.getRecords();
            total = result.getTotal();
        } else {
            spus = spuMapper.selectList(query);
        }
        if (spus.isEmpty()) {
            return R.ok(page != null ? PageResult.of(total == null ? 0 : total, List.of()) : List.of());
        }

        List<Long> spuIds = spus.stream().map(ProductSpu::getId).toList();
        List<ProductSku> skus = skuMapper.selectList(
                Wrappers.<ProductSku>lambdaQuery()
                        .in(ProductSku::getSpuId, spuIds)
                        .eq(ProductSku::getStatus, 1)
                        .orderByAsc(ProductSku::getPrice));

        Map<Long, List<ProductSku>> bySpu = skus.stream()
                .collect(Collectors.groupingBy(ProductSku::getSpuId));
        Map<Long, String> states = stockStates(storeId,
                skus.stream().map(ProductSku::getId).toList());

        List<Map<String, Object>> result = new ArrayList<>();
        for (ProductSpu spu : spus) {
            List<Map<String, Object>> skuViews = bySpu.getOrDefault(spu.getId(), List.of())
                    .stream()
                    .map(sku -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("skuId", sku.getId());
                        m.put("spec", nvl(sku.getSpec()));
                        m.put("refractiveIndex", nvl(sku.getRefractiveIndex()));
                        m.put("price", sku.getPrice());
                        m.put("stockState", states.getOrDefault(sku.getId(), "UNKNOWN"));
                        return m;
                    }).toList();

            Map<String, Object> view = new LinkedHashMap<>();
            view.put("spuId", spu.getId());
            view.put("name", nvl(spu.getName()));
            view.put("brand", nvl(spu.getBrand()));
            view.put("category", nvl(spu.getCategory()));
            view.put("image", nvl(spu.getImage()));
            // 镜架卖点：顾客判断是否适合自己、Agent 讲解的依据
            view.put("material", nvl(spu.getMaterial()));
            view.put("frameShape", nvl(spu.getFrameShape()));
            view.put("faceFit", nvl(spu.getFaceFit()));
            view.put("weightG", spu.getWeightG());
            // 镜架尺寸对外可见：顾客要用它判断是否适合自己的脸型
            view.put("frameWidthA", spu.getFrameWidthA());
            view.put("frameBridgeDbl", spu.getFrameBridgeDbl());
            view.put("frameHeightB", spu.getFrameHeightB());
            view.put("skus", skuViews);
            result.add(view);
        }
        if (page != null) {
            return R.ok(PageResult.of(total == null ? result.size() : total, result));
        }
        return R.ok(result);
    }

    public record CatalogSku(Long skuId, String category, BigDecimal price) {}

    @GetMapping("/products/specifications")
    public R<List<CatalogSku>> specifications(@RequestParam List<Long> skuIds) {
        if (skuIds.isEmpty() || skuIds.size() > 100 || skuIds.stream().anyMatch(id -> id == null || id < 1)) {
            throw new BizException(400, "一次可查询 1 至 100 个商品规格");
        }
        var skus = skuMapper.selectList(Wrappers.<ProductSku>lambdaQuery()
                .in(ProductSku::getId, skuIds).eq(ProductSku::getStatus, 1));
        if (skus.isEmpty()) return R.ok(List.of());
        var categories = spuMapper.selectList(Wrappers.<ProductSpu>lambdaQuery()
                        .in(ProductSpu::getId, skus.stream().map(ProductSku::getSpuId).distinct().toList())
                        .eq(ProductSpu::getStatus, 1))
                .stream().collect(Collectors.toMap(ProductSpu::getId, ProductSpu::getCategory));
        return R.ok(skus.stream().filter(sku -> categories.containsKey(sku.getSpuId()))
                .map(sku -> new CatalogSku(sku.getId(), categories.get(sku.getSpuId()), sku.getPrice())).toList());
    }

    /** 商品详情（按 SPU） */
    @GetMapping("/products/{spuId}")
    public R<Map<String, Object>> product(@PathVariable Long spuId,
                                          @RequestParam(required = false) Long storeId) {
        ProductSpu spu = spuMapper.selectById(spuId);
        if (spu == null || spu.getStatus() == null || spu.getStatus() != 1) {
            return R.ok(null);
        }
        List<ProductSku> skus = skuMapper.selectList(
                Wrappers.<ProductSku>lambdaQuery()
                        .eq(ProductSku::getSpuId, spuId)
                        .eq(ProductSku::getStatus, 1)
                        .orderByAsc(ProductSku::getPrice));
        Map<Long, String> states = stockStates(storeId,
                skus.stream().map(ProductSku::getId).toList());

        List<Map<String, Object>> skuViews = skus.stream().map(sku -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("skuId", sku.getId());
            m.put("spec", nvl(sku.getSpec()));
            m.put("refractiveIndex", nvl(sku.getRefractiveIndex()));
            m.put("price", sku.getPrice());
            m.put("stockState", states.getOrDefault(sku.getId(), "UNKNOWN"));
            return m;
        }).toList();

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("spuId", spu.getId());
        view.put("name", nvl(spu.getName()));
        view.put("brand", nvl(spu.getBrand()));
        view.put("category", nvl(spu.getCategory()));
        view.put("image", nvl(spu.getImage()));
        view.put("material", nvl(spu.getMaterial()));
        view.put("frameShape", nvl(spu.getFrameShape()));
        view.put("faceFit", nvl(spu.getFaceFit()));
        view.put("weightG", spu.getWeightG());
        view.put("frameWidthA", spu.getFrameWidthA());
        view.put("frameBridgeDbl", spu.getFrameBridgeDbl());
        view.put("frameHeightB", spu.getFrameHeightB());
        view.put("skus", skuViews);
        return R.ok(view);
    }

    /**
     * 批量取库存三态。库存服务不可用时不让商品页整体失败，
     * 统一返回 UNKNOWN，前端按「到店确认」处理。
     */
    private Map<Long, String> stockStates(Long storeId, List<Long> skuIds) {
        if (storeId == null || skuIds.isEmpty()) {
            return Map.of();
        }
        try {
            var resp = inventoryClient.stockStates(
                    new StockStateRequest(storeId, skuIds.stream().distinct().limit(100).toList()));
            if (resp == null || resp.getCode() != 0 || resp.getData() == null) {
                return Map.of();
            }
            return resp.getData().stream()
                    .collect(Collectors.toMap(StockStateItem::skuId, StockStateItem::state, (a, b) -> a));
        } catch (Exception e) {
            log.warn("查询库存三态失败 storeId={}，按未知处理: {}", storeId, e.getMessage());
            return Map.of();
        }
    }

    private String nvl(String v) {
        return v == null ? "" : v;
    }
}
