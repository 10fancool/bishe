package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("notify_message")
public class NotifyMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long memberId;

    /** 指定员工账号；按角色/门店发送时为空 */
    private Long userId;

    private String roleCode;

    private Long storeId;

    private String title;

    private String content;

    /** ORDER / PICKUP / POINT / SYSTEM */
    private String type;

    private String bizNo;

    /** 同一业务事件的幂等键，防止重复回调生成重复消息 */
    private String dedupeKey;

    private Integer readFlag;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
