package com.mingliang.trade.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.trade.entity.ProductSku;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ProductSkuMapper extends BaseMapper<ProductSku> {

    /**
     * 订单/加工单里的商品展示名：SPU 名称 + 规格。
     * 之前直接写 sku_code（如 FRAME-BLON-BJ1234），顾客在订单里看到的是编码而不是商品名。
     */
    @Select("""
            <script>
            SELECT s.id, s.sku_code, s.spec, s.price, s.status,
                   CONCAT(p.name, ' ', COALESCE(s.spec, '')) AS display_name
            FROM product_sku s JOIN product_spu p ON p.id=s.spu_id
            WHERE s.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<ProductSku> quotes(@Param("ids") List<Long> ids);
}
