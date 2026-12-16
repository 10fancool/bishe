package com.mingliang.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_user_session")
public class SysUserSession {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String sessionKey;
    private String refreshTokenHash;
    private String deviceName;
    private String ip;
    private String userAgent;
    private LocalDateTime createTime;
    private LocalDateTime lastSeenTime;
    private LocalDateTime expireTime;
    private Integer revoked;
}
