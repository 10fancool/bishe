package com.mingliang.user.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_resource_grant")
public class SysResourceGrant {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String permission;
    private String resourceType;
    private Long resourceId;
    private Long storeId;
    private Long sourceRequestId;
    private LocalDateTime validFrom;
    private LocalDateTime expireAt;
    private String reason;
    private String grantedBy;
    private Integer status;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
