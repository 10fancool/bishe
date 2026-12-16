package com.mingliang.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("sys_menu")
public class SysMenu {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long parentId;

    private String name;

    private String path;

    /** 权限标识，如 store:appointment:list */
    private String perm;

    private String icon;

    /** 0 目录 1 菜单 2 按钮 */
    private Integer type;

    private Integer sort;

    private Integer status;
}
