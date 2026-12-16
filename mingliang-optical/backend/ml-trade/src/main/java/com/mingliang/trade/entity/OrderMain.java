package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("order_main")
public class OrderMain {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;

    private Long memberId;

    /** 权益人 memberId 与经办人分离，员工代下单不共享顾客账号。 */
    private Long operatorUserId;
    private String operatorName;
    private String delegationReason;

    /** 绑定的验光处方 ID，下单后不可更换 */
    private Long prescriptionId;

    private Long storeId;

    private BigDecimal totalAmount;

    private Long memberCouponId;
    private BigDecimal couponDiscount;

    private Integer pointsUsed;

    private BigDecimal pointsDiscount;

    private Integer pointsEarned;

    /** STOCK 库存片 / CUSTOM 定制片 */
    private String lensType;

    /** STORE 到店自取 / EXPRESS 快递 */
    private String pickupType;

    /** 见 OrderStatus */
    private String status;

    private LocalDateTime payTime;

    private LocalDateTime expectTime;

    /** 取镜码，支付后生成 */
    private String pickupCode;

    /** WAITING 待取 / PICKED 已取 */
    private String pickupStatus;

    private LocalDateTime pickupTime;

    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /** 列表展示字段，不落库，避免前端直接暴露数据库 ID。 */
    @TableField(exist = false)
    private String memberName;
    @TableField(exist = false)
    private String storeName;
    @TableField(exist = false)
    private String prescriptionNo;
    @TableField(exist = false)
    private Boolean requiresPrescription;

    private LocalDateTime auditTime;
    private LocalDateTime payDeadline;
    private LocalDateTime arrivedTime;
    private LocalDateTime cancelTime;
    private String cancelReason;
    private LocalDateTime finishTime;
    private String pendingAction;
    private Integer version;
    private LocalDateTime updateTime;
}
