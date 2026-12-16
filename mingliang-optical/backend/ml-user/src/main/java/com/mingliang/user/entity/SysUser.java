package com.mingliang.user.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    private String password;

    private String realName;

    private String phone;

    private Long storeId;

    /** 消费者账号绑定的会员 ID，员工账号为空 */
    private Long memberId;

    /** 1 启用 0 停用 */
    private Integer status;

    /** 会话版本。停用、强制下线或重置权限时递增，使旧 JWT 立即失效。 */
    private Integer sessionVersion;

    /** 连续登录失败次数，成功登录后清零 */
    private Integer failedLoginCount;

    /** 短期登录锁定截止时间，不是账号停用 */
    private LocalDateTime loginLockedUntil;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
