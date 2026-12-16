package com.mingliang.store.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Data
@TableName("appointment")
public class Appointment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String appointmentNo;

    private Long memberId;

    private Long storeId;

    private Long optometristId;

    private Long slotId;

    private LocalDate appointDate;

    private LocalTime startTime;

    /** BOOKED / ARRIVED / FINISHED / CANCELLED */
    private String status;

    /** 权益人为 memberId，经办人为当前登录员工；顾客本人办理时两者一致。 */
    private Long operatorUserId;
    private String operatorName;
    private String delegationReason;
    private String requestId;
    /** 预约来源：AGENT 表示由智能顾问确认后提交 */
    private String source;
    private Integer version;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
