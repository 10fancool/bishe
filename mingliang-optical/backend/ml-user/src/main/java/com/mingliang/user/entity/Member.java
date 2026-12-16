package com.mingliang.user.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("member")
public class Member {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String phone;

    private String name;

    /** 普通 / 银卡 / 金卡 */
    private String level;

    private Integer points;

    private Long storeId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
