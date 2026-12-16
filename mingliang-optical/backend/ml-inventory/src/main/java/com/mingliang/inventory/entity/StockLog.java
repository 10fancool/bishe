package com.mingliang.inventory.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("stock_log")
public class StockLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long skuId;

    private Long storeId;

    /** LOCK / RELEASE / CONFIRM / UNCONFIRM / INBOUND / OUTBOUND / TRANSFER_IN / TRANSFER_OUT / STOCKTAKE */
    private String bizType;

    private String bizNo;

    private Integer changeQty;

    private Integer beforeQty;

    private Integer afterQty;

    /** 操作人：入库/锁定/释放/确认时记录 */
    private Long operatorUserId;
    private String operatorName;

    /** 出库/调拨/盘点必填的原因，用于事后追责 */
    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
