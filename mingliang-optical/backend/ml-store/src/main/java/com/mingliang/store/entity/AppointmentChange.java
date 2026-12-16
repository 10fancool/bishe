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
@TableName("appointment_change")
public class AppointmentChange {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long appointmentId;
    private String appointmentNo;
    private Long memberId;
    private Long storeId;

    private Long fromSlotId;
    private LocalDate fromDate;
    private LocalTime fromStartTime;

    private Long toSlotId;
    private LocalDate toDate;
    private LocalTime toStartTime;

    /** RESCHEDULE / CANCEL */
    private String changeType;
    private String reason;
    private Long operatorUserId;
    private String operatorName;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
