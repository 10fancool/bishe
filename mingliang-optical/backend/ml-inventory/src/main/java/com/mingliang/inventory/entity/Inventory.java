package com.mingliang.inventory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 门店库存。可用量 = qty - locked。
 */
@Data
@TableName("inventory")
public class Inventory {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long skuId;

    private String skuName;

    private Long storeId;

    private Integer qty;

    private Integer locked;

    /** 已包含在 locked 中的历史待核对量。 */
    private Integer legacyLocked;

    public int getAvailable() {
        return (qty == null ? 0 : qty) - (locked == null ? 0 : locked);
    }

    /** 可用量低于或等于该值时进入库存紧张状态。 */
    private Integer warnThreshold;

    /** 乐观锁版本号 */
    private Integer version;
}
