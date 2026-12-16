package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("product_sku")
public class ProductSku {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long spuId;

    private String skuCode;

    /** 规格，如 -3.50/-1.25 或 52□18-145 */
    private String spec;

    /** 折射率，镜片专用 */
    private String refractiveIndex;

    private BigDecimal price;

    private Integer status;
    @TableField(exist = false)
    private String displayName;
}
