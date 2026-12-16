package com.mingliang.user.vo;

import java.time.LocalDateTime;

public record SessionVO(
        Long id,
        String deviceName,
        String ip,
        LocalDateTime createTime,
        LocalDateTime lastSeenTime,
        LocalDateTime expireTime,
        boolean current
) {
}
