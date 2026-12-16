package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("repair_order")
public class RepairOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String repairNo;

    private String orderNo;

    private Long memberId;

    private Long storeId;

    private Long operatorUserId;
    private String operatorName;
    private String delegationReason;
    private String requestId;

    /** 镜架变形 / 螺丝松动 / 鼻托更换 / 镜片崩边 / 其他 */
    private String type;

    private String description;

    /** PENDING / PROCESSING / DONE / REJECTED */
    private String status;

    private String handler;

    private String reply;

    private LocalDateTime finishTime;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
