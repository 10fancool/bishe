package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单状态流转事件。前台"配镜进度时间轴"直接读这张表。
 */
@Data
@TableName("order_event")
public class OrderEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;

    private String fromStatus;

    private String toStatus;

    private String operator;

    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
