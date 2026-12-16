package com.mingliang.user.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class RoleAssignmentVO {

    private String roleCode;
    private String roleName;
    private LocalDateTime expireAt;
    private String reason;
    private String grantedBy;
}
