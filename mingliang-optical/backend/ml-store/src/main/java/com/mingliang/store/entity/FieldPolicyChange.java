package com.mingliang.store.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("field_policy_change")
public class FieldPolicyChange {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long policyId;
    private String roleCode;
    private String oldLevel;
    private String newLevel;
    private Integer version;
    private String changedBy;
    private String reason;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
