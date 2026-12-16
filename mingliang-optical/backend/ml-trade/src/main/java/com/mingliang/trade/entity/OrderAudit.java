package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单审核记录。
 *
 * 与 order_event 的分工：
 *   - order_event 记「状态怎么变的」，前台时间轴用；
 *   - order_audit 记「谁审的、通过还是驳回、为什么」，职责分离的举证材料。
 */
@Data
@TableName("order_audit")
public class OrderAudit {

    public static final String PASS = "PASS";
    public static final String REJECT = "REJECT";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;

    /** PASS / REJECT */
    private String action;

    private Long auditorUserId;

    private String auditorName;

    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
