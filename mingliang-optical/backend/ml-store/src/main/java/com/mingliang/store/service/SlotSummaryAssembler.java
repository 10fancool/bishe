package com.mingliang.store.service;

import com.mingliang.store.entity.ScheduleSlot;
import com.mingliang.store.vo.SlotSummaryVO;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 号源统计组装（纯函数，便于单测）：
 * 总量 → 按日期分组（含时段明细）→ 按验光师分组。
 */
public final class SlotSummaryAssembler {

    private SlotSummaryAssembler() {
    }

    public static SlotSummaryVO build(List<ScheduleSlot> slots,
                                      Map<Long, String> optometristNames,
                                      Map<Long, String> storeNames,
                                      LocalDate dateFrom,
                                      LocalDate dateTo,
                                      Long scopeStoreId) {
        long slotCount = 0;
        long capacity = 0;
        long booked = 0;

        Map<LocalDate, List<ScheduleSlot>> byDate = new LinkedHashMap<>();
        Map<Long, OptTotals> byOpto = new LinkedHashMap<>();

        for (ScheduleSlot slot : slots) {
            int cap = slot.getCapacity() == null ? 0 : slot.getCapacity();
            int bk = slot.getBooked() == null ? 0 : slot.getBooked();
            slotCount++;
            capacity += cap;
            booked += bk;

            byDate.computeIfAbsent(slot.getWorkDate(), k -> new ArrayList<>()).add(slot);

            OptTotals totals = byOpto.computeIfAbsent(slot.getOptometristId(), k -> new OptTotals());
            totals.slotCount++;
            totals.capacity += cap;
            totals.booked += bk;
        }

        List<SlotSummaryVO.DayStat> days = new ArrayList<>();
        byDate.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    LocalDate date = entry.getKey();
                    List<ScheduleSlot> list = entry.getValue().stream()
                            .sorted(Comparator.comparing(ScheduleSlot::getOptometristId)
                                    .thenComparing(ScheduleSlot::getStartTime,
                                            Comparator.nullsLast(Comparator.naturalOrder())))
                            .toList();
                    long dCount = 0, dCap = 0, dBk = 0;
                    List<SlotSummaryVO.SlotRow> rows = new ArrayList<>();
                    for (ScheduleSlot s : list) {
                        int cap = s.getCapacity() == null ? 0 : s.getCapacity();
                        int bk = s.getBooked() == null ? 0 : s.getBooked();
                        dCount++;
                        dCap += cap;
                        dBk += bk;
                        rows.add(new SlotSummaryVO.SlotRow(
                                s.getId(), s.getStoreId(),
                                storeNames.getOrDefault(s.getStoreId(), "门店 " + s.getStoreId()),
                                s.getOptometristId(),
                                optometristNames.getOrDefault(s.getOptometristId(), "验光师 " + s.getOptometristId()),
                                s.getStartTime() == null ? "" : s.getStartTime().toString(),
                                s.getEndTime() == null ? "" : s.getEndTime().toString(),
                                cap, bk, Math.max(0, cap - bk)));
                    }
                    days.add(new SlotSummaryVO.DayStat(
                            date.toString(), dCount, dCap, dBk, Math.max(0, dCap - dBk), rows));
                });

        List<SlotSummaryVO.OptometristStat> optometrists = byOpto.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new SlotSummaryVO.OptometristStat(
                        entry.getKey(),
                        optometristNames.getOrDefault(entry.getKey(), "验光师 " + entry.getKey()),
                        entry.getValue().slotCount,
                        entry.getValue().capacity,
                        entry.getValue().booked,
                        Math.max(0, entry.getValue().capacity - entry.getValue().booked)))
                .toList();

        return new SlotSummaryVO(
                dateFrom.toString(), dateTo.toString(),
                scopeStoreId,
                scopeStoreId == null ? "全部门店" : storeNames.getOrDefault(scopeStoreId, "门店 " + scopeStoreId),
                slotCount, capacity, booked, Math.max(0, capacity - booked),
                days, optometrists);
    }

    private static final class OptTotals {
        long slotCount;
        long capacity;
        long booked;
    }
}
