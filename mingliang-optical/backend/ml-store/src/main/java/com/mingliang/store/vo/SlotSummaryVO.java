package com.mingliang.store.vo;

import java.util.List;

/**
 * 号源统计视图：总量 + 按日期分组 + 按验光师分组，一次请求返回，
 * 前端「号源管理」页（店铺端 / 管理端）只读展示。
 */
public record SlotSummaryVO(
        String dateFrom,
        String dateTo,
        Long storeId,
        String storeName,
        long slotCount,
        long totalCapacity,
        long totalBooked,
        long totalAvailable,
        List<DayStat> days,
        List<OptometristStat> optometrists
) {

    /** 某一天的号源合计 + 当天各时段明细（按验光师、开始时间排序） */
    public record DayStat(
            String date,
            long slotCount,
            long capacity,
            long booked,
            long available,
            List<SlotRow> slots
    ) {
    }

    /** 单个号源时段 */
    public record SlotRow(
            Long id,
            Long storeId,
            String storeName,
            Long optometristId,
            String optometristName,
            String startTime,
            String endTime,
            int capacity,
            int booked,
            int available
    ) {
    }

    /** 某个验光师的号源合计 */
    public record OptometristStat(
            Long optometristId,
            String name,
            long slotCount,
            long capacity,
            long booked,
            long available
    ) {
    }
}
