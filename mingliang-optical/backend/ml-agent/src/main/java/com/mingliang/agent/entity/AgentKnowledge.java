package com.mingliang.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("agent_knowledge")
public class AgentKnowledge {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String category;

    private String title;

    private String content;
}
