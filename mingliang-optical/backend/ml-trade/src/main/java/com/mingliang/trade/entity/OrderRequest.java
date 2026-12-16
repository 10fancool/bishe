package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 下单幂等表。requestId 唯一，重复提交直接返回已创建的订单。
 */
@Data
@TableName("order_request")
public class OrderRequest {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String requestId;

    private String orderNo;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
