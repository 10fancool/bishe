package com.mingliang.store.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 顾客主动签发的限时跨店处方调阅授权。 */
@Data
@TableName("rx_share_grant")
public class RxShareGrant {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String grantCode;
    private Long recordId;
    private Long memberId;
    private Long sourceStoreId;
    private Long targetStoreId;
    private Long targetUserId;
    private LocalDateTime expiresAt;
    private LocalDateTime usedAt;
    private LocalDateTime createTime;
}
