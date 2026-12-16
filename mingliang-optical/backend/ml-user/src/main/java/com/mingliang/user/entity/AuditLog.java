package com.mingliang.user.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("audit_log")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String username;

    /** LOGIN / ORDER_ADVANCE / PICKUP / RX_REVIEW … */
    private String action;

    private String detail;

    private String ip;

    private String traceId;

    /** 操作发生时的门店与角色快照，便于门店级审计 */
    private Long storeId;
    private String roleCode;

    /** SUCCESS / DENY / FAIL */
    private String result;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
