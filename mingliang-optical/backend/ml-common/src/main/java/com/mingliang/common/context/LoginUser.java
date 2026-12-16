package com.mingliang.common.context;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * 当前登录用户。由网关解析 JWT 后，通过请求头透传到各服务。
 * memberId 只有消费者账号才有值，服务端用它判断"是不是本人"。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginUser implements Serializable {

    private Long userId;
    private String username;
    private Long storeId;
    private Long memberId;
    private List<String> roles;
    private List<String> resourceGrants;
    private String sessionId;
    private boolean internal;

    /** 兼容既有测试/调用方的 7 参数构造。 */
    public LoginUser(Long userId, String username, Long storeId, Long memberId,
                     List<String> roles, List<String> resourceGrants, boolean internal) {
        this(userId, username, storeId, memberId, roles, resourceGrants, null, internal);
    }
}
