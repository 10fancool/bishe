package com.mingliang.store.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 验光师档案。
 */
@Data
@TableName("optometrist")
public class Optometrist {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long storeId;

    /** 关联的员工登录账号 sys_user.id，为空表示尚未关联 */
    private Long userId;

    private String name;

    private String phone;

    /** 男 / 女 */
    private String gender;

    /** 高级验光师 / 国家二级 / 国家三级 */
    private String title;

    /** 执业证书编号 */
    private String certNo;

    private Integer years;

    /** 擅长方向，逗号分隔 */
    private String tags;

    /** 个人简介 */
    private String intro;

    /** 入职日期 */
    private LocalDate hireDate;

    /** 1 在岗 0 离岗 */
    private Integer status;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
