package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("notify_outbox")
public class NotifyOutbox {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long memberId;
    private String title;
    private String content;
    private String type;
    private String bizNo;
    private String dedupeKey;
    private String status;
    private Integer retryCount;
    private LocalDateTime nextRetry;
    private String lastError;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
