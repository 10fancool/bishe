package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("notify_preference")
public class NotifyPreference {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long memberId;

    /** 营销通知默认关闭 */
    private Boolean marketingEnabled;

    /** 预约提醒默认开启，可由顾客关闭 */
    private Boolean appointmentReminderEnabled;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
