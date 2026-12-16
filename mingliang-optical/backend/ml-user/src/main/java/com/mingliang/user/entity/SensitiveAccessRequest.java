package com.mingliang.user.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sensitive_access_request")
public class SensitiveAccessRequest {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long requesterUserId;
    private String requesterName;
    private String targetType;
    private Long targetId;
    private Long storeId;
    private String ticketNo;
    private String reason;
    private Integer requestedMinutes;

    /** PENDING / APPROVED / REJECTED / REVOKED / EXPIRED */
    private String status;
    private Long approverUserId;
    private String approverName;
    private String approveComment;
    private LocalDateTime approveTime;
    private LocalDateTime expireAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
