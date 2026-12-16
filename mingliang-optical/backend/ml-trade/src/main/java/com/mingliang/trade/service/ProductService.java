package com.mingliang.trade.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.trade.client.InventoryClient;
import com.mingliang.trade.dto.ProductSkuDTO;
import com.mingliang.trade.dto.ProductSpuDTO;
import com.mingliang.trade.dto.SkuNameSyncRequest;
import com.mingliang.trade.entity.ProductSku;
import com.mingliang.trade.entity.ProductSpu;
import com.mingliang.trade.mapper.ProductSkuMapper;
import com.mingliang.trade.mapper.ProductSpuMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductSpuMapper spuMapper;
    private final ProductSkuMapper skuMapper;
    private final InventoryClient inventoryClient;
    private final AuditReporter auditReporter;

    @Transactional(rollbackFor = Exception.class)
    public ProductSpu createSpu(ProductSpuDTO dto) {
        ProductSpu spu = new ProductSpu();
        apply(spu, dto);
        spuMapper.insert(spu);
        auditReporter.report("PRODUCT_SPU_CREATE",
                "新增商品 SPU #" + spu.getId() + " " + spu.getName());
        return spu;
    }

    @Transactional(rollbackFor = Exception.class)
    public ProductSpu updateSpu(Long id, ProductSpuDTO dto) {
        ProductSpu spu = spuMapper.selectById(id);
        if (spu == null) {
            throw new BizException("商品不存在");
        }
        apply(spu, dto);
        spuMapper.updateById(spu);
        // SPU 名称可能影响其下所有 SKU 的库存展示名
        syncSkuNames(spu);
        auditReporter.report("PRODUCT_SPU_UPDATE", "编辑商品 SPU #" + id + " " + spu.getName());
        return spu;
    }

    @Transactional(rollbackFor = Exception.class)
    public ProductSku createSku(ProductSkuDTO dto) {
        if (spuMapper.selectById(dto.spuId()) == null) {
            throw new BizException("SPU 不存在");
        }
        ProductSku sku = new ProductSku();
        apply(sku, dto);
        skuMapper.insert(sku);
        auditReporter.report("PRODUCT_SKU_CREATE",
                "新增 SKU #" + sku.getId() + " " + sku.getSkuCode());
        return sku;
    }

    @Transactional(rollbackFor = Exception.class)
    public ProductSku updateSku(Long id, ProductSkuDTO dto) {
        ProductSku sku = skuMapper.selectById(id);
        if (sku == null) {
            throw new BizException("SKU 不存在");
        }
        apply(sku, dto);
        skuMapper.updateById(sku);
        // 规格或所属 SPU 变化后，库存里的展示名要跟着更新
        ProductSpu spu = spuMapper.selectById(sku.getSpuId());
        if (spu != null) {
            syncSkuName(spu.getName(), sku);
        }
        auditReporter.report("PRODUCT_SKU_UPDATE",
                "编辑 SKU #" + id + " " + sku.getSkuCode() + "，价格 " + sku.getPrice());
        return sku;
    }

    /** 上下架用状态位，不做物理删除，避免历史订单关联不上 */
    @Transactional(rollbackFor = Exception.class)
    public void toggleSpu(Long id, Integer status) {
        ProductSpu spu = spuMapper.selectById(id);
        if (spu == null) {
            throw new BizException("商品不存在");
        }
        spu.setStatus(status);
        spuMapper.updateById(spu);
        auditReporter.report("PRODUCT_SPU_STATUS",
                "商品 SPU #" + id + " " + spu.getName() + " 状态改为 " + status);
    }

    @Transactional(rollbackFor = Exception.class)
    public void toggleSku(Long id, Integer status) {
        ProductSku sku = skuMapper.selectById(id);
        if (sku == null) {
            throw new BizException("SKU 不存在");
        }
        sku.setStatus(status);
        skuMapper.updateById(sku);
        auditReporter.report("PRODUCT_SKU_STATUS",
                "SKU #" + id + " " + sku.getSkuCode() + " 状态改为 " + status);
    }

    private void apply(ProductSpu spu, ProductSpuDTO dto) {
        spu.setName(dto.name());
        spu.setBrand(dto.brand());
        spu.setCategory(dto.category());
        spu.setImage(dto.image());
        spu.setMaterial(dto.material());
        spu.setFrameShape(dto.frameShape());
        spu.setFaceFit(dto.faceFit());
        spu.setWeightG(dto.weightG());
        spu.setFrameWidthA(dto.frameWidthA());
        spu.setFrameBridgeDbl(dto.frameBridgeDbl());
        spu.setFrameHeightB(dto.frameHeightB());
        spu.setStatus(dto.status() == null ? 1 : dto.status());
    }

    private void apply(ProductSku sku, ProductSkuDTO dto) {
        sku.setSpuId(dto.spuId());
        sku.setSkuCode(dto.skuCode());
        sku.setSpec(dto.spec());
        sku.setRefractiveIndex(dto.refractiveIndex());
        sku.setPrice(dto.price());
        sku.setStatus(dto.status() == null ? 1 : dto.status());
    }

    /** 商品改名后把「SPU 名称 + 规格」推给库存服务，失败只记日志，不阻断商品维护。 */
    private void syncSkuNames(ProductSpu spu) {
        List<ProductSku> skus = skuMapper.selectList(Wrappers.<ProductSku>lambdaQuery()
                .eq(ProductSku::getSpuId, spu.getId()));
        for (ProductSku sku : skus) {
            syncSkuName(spu.getName(), sku);
        }
    }

    private void syncSkuName(String spuName, ProductSku sku) {
        String name = joinName(spuName, sku.getSpec());
        if (name.isEmpty()) {
            return;
        }
        try {
            R<Void> result = inventoryClient.syncSkuName(new SkuNameSyncRequest(sku.getId(), name));
            if (result == null || result.getCode() != 0) {
                log.warn("同步库存 SKU 名称失败 skuId={}, msg={}",
                        sku.getId(), result == null ? "空响应" : result.getMsg());
            }
        } catch (Exception e) {
            log.warn("同步库存 SKU 名称异常 skuId={}", sku.getId(), e);
        }
    }

    private String joinName(String spuName, String spec) {
        String name = spuName == null ? "" : spuName.trim();
        String suffix = spec == null ? "" : spec.trim();
        if (suffix.isEmpty()) {
            return name;
        }
        return name.isEmpty() ? suffix : name + " " + suffix;
    }
}
