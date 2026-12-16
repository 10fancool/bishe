package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("member_coupon")
public class MemberCoupon {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String couponNo;
    private Long templateId;
    private Long memberId;
    /** UNUSED / USED / EXPIRED */
    private String status;
    private LocalDateTime receiveTime;
    private LocalDateTime expireAt;
    private LocalDateTime usedTime;
    private String orderNo;
}
