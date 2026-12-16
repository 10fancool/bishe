package com.mingliang.store.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 号源。并发预约的核心表：
 * 靠 booked < capacity 的条件更新保证不超约，不依赖锁。
 */
@Data
@TableName("schedule_slot")
public class ScheduleSlot {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long storeId;

    private Long optometristId;

    private LocalDate workDate;

    private LocalTime startTime;

    private LocalTime endTime;

    private Integer capacity;

    private Integer booked;

    /** 1 可约 0 停用 */
    private Integer status;
}
