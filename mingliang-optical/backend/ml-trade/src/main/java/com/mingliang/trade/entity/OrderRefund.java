package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单退款 / 退货申请。
 * pending_order_no 是数据库生成列，只用于保证「同一订单只有一条待审核」，不在实体里映射。
 */
@Data
@TableName("order_refund")
public class OrderRefund {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;
    private Long memberId;
    private Long storeId;

    /** REFUND 退款 / RETURN 退货 */
    private String type;

    /** 申请前的订单状态，驳回时恢复到这里 */
    private String previousStatus;

    private String reason;

    /** 申请退款金额，当前按整单金额 */
    private BigDecimal amount;

    /** PENDING / APPROVED / REJECTED / CANCELLED */
    private String status;

    private Long requestedByUserId;
    private String requestedByName;
    private Long reviewedByUserId;
    private String reviewedByName;
    private String reviewRemark;
    private LocalDateTime createTime;
    private LocalDateTime reviewTime;
}
