package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("lab_order")
public class LabOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String labNo;

    private String orderNo;

    private Long storeId;

    private Long memberId;

    private String skuName;

    /** STOCK 库存片 / CUSTOM 定制片 */
    private String lensType;

    /** 已完成到第几道工序，0 表示还没开始 */
    private Integer currentSeq;

    /** PROCESSING / DONE */
    private String status;

    private LocalDateTime expectTime;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
