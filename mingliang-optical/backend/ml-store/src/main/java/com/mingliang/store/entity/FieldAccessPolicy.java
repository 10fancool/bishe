package com.mingliang.store.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("field_access_policy")
public class FieldAccessPolicy {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String businessObject;
    private String roleCode;
    private String accessLevel;
    private Integer version;
    private String updatedBy;
    private LocalDateTime updateTime;
}
