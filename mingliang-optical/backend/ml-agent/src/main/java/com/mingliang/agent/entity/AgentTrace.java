package com.mingliang.agent.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 每次对话的完整轨迹：输入、工具链、耗时、token。
 * 答辩时打开这张表，一条对话怎么跑的清清楚楚。
 */
@Data
@TableName("agent_trace")
public class AgentTrace {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String sessionId;

    /** 发起本次对话的登录账号（谁问的） */
    private Long userId;

    /** 本次对话的权益会员：顾客是本人，员工代客时是被代办的顾客 */
    private Long memberId;

    /** 发起时的角色快照，逗号分隔；用于事后判断「这个账号当时凭什么能看到这条数据」 */
    private String roles;

    private String question;

    private String answer;

    private String toolCalls;

    private Integer tokens;

    private Long latencyMs;

    private Integer success;

    /** 1 表示本次回答来自规则兜底而非模型，用于统计模型可用率 */
    private Integer fallback;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
