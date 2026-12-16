package com.mingliang.trade.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("lab_process_node")
public class LabProcessNode {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String labNo;

    private String nodeCode;

    private String nodeName;

    private Integer seq;

    /** PENDING / DONE */
    private String status;

    private String operator;

    private String remark;

    private LocalDateTime finishTime;
}
