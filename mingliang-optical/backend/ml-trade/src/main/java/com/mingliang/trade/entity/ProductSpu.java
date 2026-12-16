package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("product_spu")
public class ProductSpu {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private String brand;

    /** FRAME 镜架 / LENS 镜片 */
    private String category;

    private String image;

    /** 材质：纯钛 / TR90 / 板材 / 合金 */
    private String material;

    /** 框型：全框 方框 / 半框 / 无框 等 */
    private String frameShape;

    /** 适合脸型：圆脸、方脸、长脸、鹅蛋脸 */
    private String faceFit;

    /** 整架重量(g) */
    private Integer weightG;

    /** 镜架专用：镜圈宽度 A(mm) */
    private Integer frameWidthA;

    /** 镜架专用：鼻梁距 DBL(mm) */
    private Integer frameBridgeDbl;

    /** 镜架专用：框高 B(mm)，与 A 一起近似计算有效直径 ED = √(A²+B²) */
    private Integer frameHeightB;

    private Integer status;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
