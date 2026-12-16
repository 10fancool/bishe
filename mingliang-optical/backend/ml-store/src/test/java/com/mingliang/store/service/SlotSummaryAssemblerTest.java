package com.mingliang.store.service;

import com.mingliang.store.entity.ScheduleSlot;
import com.mingliang.store.vo.SlotSummaryVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 号源统计组装：总量 / 按日期分组（时段明细）/ 按验光师分组。
 */
class SlotSummaryAssemblerTest {

    @Test
    void groupsByDateAndOptometristWithTotals() {
        LocalDate d1 = LocalDate.of(2026, 12, 10);
        LocalDate d2 = LocalDate.of(2026, 12, 11);

        List<ScheduleSlot> slots = List.of(
                slot(1L, 1L, 101L, d1, "09:00", 4, 2),
                slot(2L, 1L, 101L, d1, "10:00", 2, 0),
                slot(3L, 1L, 102L, d1, "09:30", 1, 1),
                slot(4L, 1L, 101L, d2, "09:00", 3, 1)
        );
        Map<Long, String> names = Map.of(101L, "李静", 102L, "王磊");
        Map<Long, String> stores = Map.of(1L, "中华城店");

        SlotSummaryVO vo = SlotSummaryAssembler.build(slots, names, stores, d1, d2, 1L);

        // 总量
        assertEquals(4, vo.slotCount());
        assertEquals(10, vo.totalCapacity());
        assertEquals(4, vo.totalBooked());
        assertEquals(6, vo.totalAvailable());
        assertEquals("中华城店", vo.storeName());

        // 按日期分组
        assertEquals(2, vo.days().size());
        SlotSummaryVO.DayStat day1 = vo.days().get(0);
        assertEquals(d1.toString(), day1.date());
        assertEquals(3, day1.slotCount());
        assertEquals(7, day1.capacity());
        assertEquals(3, day1.booked());
        assertEquals(4, day1.available());
        // 时段明细按验光师、开始时间排序
        assertEquals("李静", day1.slots().get(0).optometristName());
        assertEquals("09:00", day1.slots().get(0).startTime());
        assertEquals("王磊", day1.slots().get(2).optometristName());
        assertEquals(2, day1.slots().get(1).available());

        // 按验光师分组
        assertEquals(2, vo.optometrists().size());
        SlotSummaryVO.OptometristStat opto1 = vo.optometrists().get(0);
        assertEquals(101L, opto1.optometristId());
        assertEquals("李静", opto1.name());
        assertEquals(3, opto1.slotCount());
        assertEquals(9, opto1.capacity());
        assertEquals(3, opto1.booked());
        assertEquals(6, opto1.available());
    }

    @Test
    void allStoreScopeUsesSummaryLabelAndEmptyGroups() {
        SlotSummaryVO vo = SlotSummaryAssembler.build(List.of(), Map.of(), Map.of(),
                LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11), null);
        assertEquals("全部门店", vo.storeName());
        assertEquals(0, vo.slotCount());
        assertTrue(vo.days().isEmpty());
        assertTrue(vo.optometrists().isEmpty());
    }

    private ScheduleSlot slot(Long id, Long storeId, Long optoId, LocalDate date,
                              String start, int capacity, int booked) {
        ScheduleSlot s = new ScheduleSlot();
        s.setId(id);
        s.setStoreId(storeId);
        s.setOptometristId(optoId);
        s.setWorkDate(date);
        s.setStartTime(LocalTime.parse(start));
        s.setEndTime(LocalTime.parse(start).plusMinutes(30));
        s.setCapacity(capacity);
        s.setBooked(booked);
        s.setStatus(1);
        return s;
    }
}
