package com.mingliang.store.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 验光单。OD = 右眼，OS = 左眼。
 */
@Data
@TableName("optometry_record")
public class OptometryRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String recordNo;

    private Long memberId;

    private Long storeId;

    private Long optometristId;

    private LocalDate examDate;

    /** 处方失效日期：超过此日期不得用于下单 */
    private LocalDate validUntil;

    // 右眼 OD
    private BigDecimal odSph;
    private BigDecimal odCyl;
    private Integer odAxis;
    private BigDecimal odAdd;
    private String odVa;

    // 左眼 OS
    private BigDecimal osSph;
    private BigDecimal osCyl;
    private Integer osAxis;
    private BigDecimal osAdd;
    private String osVa;

    private BigDecimal pd;

    /** 右眼单眼瞳距(mm)：加工定位依据，pd 仅作展示与兼容 */
    private BigDecimal pdOd;

    /** 左眼单眼瞳距(mm) */
    private BigDecimal pdOs;

    private BigDecimal phOd;
    private BigDecimal phOs;
    private BigDecimal iopOd;
    private BigDecimal iopOs;

    /** 电脑验光 / 综合验光仪 / 主觉插片 */
    private String examType;

    private String remark;

    /** NORMAL / HIGH */
    private String riskLevel;

    /** 验配提示：老视/渐进等，只提示不走审批，与 riskLevel 分开 */
    private String fittingFlag;

    private String riskReason;

    /** NOT_REQUIRED / PENDING / APPROVED / REJECTED */
    private String reviewStatus;

    private String reviewRemark;

    private String reviewer;

    private LocalDateTime reviewTime;

    /** DRAFT 草稿 / SUBMITTED 已提交 */
    private String formStatus;

    /** 草稿乐观锁版本，每次保存成功后递增 */
    private Integer version;

    /** 草稿归属账号；多人共用终端时用于阻止串用草稿 */
    private Long ownerUserId;
    private String ownerName;
    private String lastModifiedBy;
    private LocalDateTime updateTime;

    /** 更正版本指向被更正的原始验光单，原始记录不被覆盖 */
    private Long supersedesId;
    private String correctionReason;

    /** 当前请求对应的验光字段披露级别，不落库 */
    @TableField(exist = false)
    private String disclosureLevel;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Boolean superseded;
}
