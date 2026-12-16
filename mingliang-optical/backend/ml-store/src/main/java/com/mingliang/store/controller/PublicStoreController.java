package com.mingliang.store.controller;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.result.R;
import com.mingliang.store.entity.Optometrist;
import com.mingliang.store.entity.ScheduleSlot;
import com.mingliang.store.entity.Store;
import com.mingliang.store.mapper.OptometristMapper;
import com.mingliang.store.mapper.ScheduleSlotMapper;
import com.mingliang.store.mapper.StoreMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 游客态只读接口：未登录也能看门店、验光师和号源。
 *
 * 网关白名单放行 /api/store/public/**，因此这里**只能出现公开信息**：
 * 门店的经营信息可以公开，验光师的手机号、证件号、入职日期一律不返回；
 * 号源只给出「有号 / 约满」，不暴露 capacity 与 booked 的具体数字，
 * 否则等于把每家店的排班饱和度公开给同行。
 */
@RestController
@RequestMapping("/store/public")
@RequiredArgsConstructor
public class PublicStoreController {

    private final StoreMapper storeMapper;
    private final OptometristMapper optometristMapper;
    private final ScheduleSlotMapper slotMapper;

    /** 营业中的门店列表 */
    @GetMapping("/stores")
    public R<List<Map<String, Object>>> stores() {
        List<Store> stores = storeMapper.selectList(
                Wrappers.<Store>lambdaQuery().eq(Store::getStatus, 1).orderByAsc(Store::getId));
        return R.ok(stores.stream().map(this::storeView).toList());
    }

    /** 门店详情 */
    @GetMapping("/stores/{id}")
    public R<Map<String, Object>> store(@PathVariable Long id) {
        Store store = storeMapper.selectById(id);
        if (store == null || store.getStatus() == null || store.getStatus() != 1) {
            return R.ok(null);
        }
        return R.ok(storeView(store));
    }

    /** 门店在职验光师（不含手机号与证件号） */
    @GetMapping("/stores/{id}/optometrists")
    public R<List<Map<String, Object>>> optometrists(@PathVariable Long id) {
        List<Optometrist> list = optometristMapper.selectList(
                Wrappers.<Optometrist>lambdaQuery()
                        .eq(Optometrist::getStoreId, id)
                        .eq(Optometrist::getStatus, 1)
                        .orderByAsc(Optometrist::getId));
        return R.ok(list.stream().map(o -> Map.<String, Object>of(
                "id", o.getId(),
                "name", nvl(o.getName()),
                "title", nvl(o.getTitle()),
                "years", o.getYears() == null ? 0 : o.getYears(),
                "tags", nvl(o.getTags()),
                "intro", nvl(o.getIntro())
        )).toList());
    }

    /** 某验光师某天的号源：只返回有号/约满 */
    @GetMapping("/slots")
    public R<List<Map<String, Object>>> slots(@RequestParam Long optometristId,
                                              @RequestParam String date) {
        LocalDate workDate;
        try {
            workDate = LocalDate.parse(date);
        } catch (Exception e) {
            return R.fail("日期格式应为 yyyy-MM-dd");
        }
        List<ScheduleSlot> slots = slotMapper.selectList(
                Wrappers.<ScheduleSlot>lambdaQuery()
                        .eq(ScheduleSlot::getOptometristId, optometristId)
                        .eq(ScheduleSlot::getWorkDate, workDate)
                        .eq(ScheduleSlot::getStatus, 1)
                        .orderByAsc(ScheduleSlot::getStartTime));

        return R.ok(slots.stream().map(s -> {
            int capacity = s.getCapacity() == null ? 0 : s.getCapacity();
            int booked = s.getBooked() == null ? 0 : s.getBooked();
            boolean available = capacity - booked > 0 && s.getStartTime() != null
                    && workDate.atTime(s.getStartTime()).isAfter(LocalDateTime.now());
            return Map.<String, Object>of(
                    "id", s.getId(),
                    "startTime", s.getStartTime() == null ? "" : s.getStartTime().toString(),
                    "endTime", s.getEndTime() == null ? "" : s.getEndTime().toString(),
                    "state", available ? "AVAILABLE" : "FULL"
            );
        }).toList());
    }

    /**
     * 按日期聚合所有营业门店的可预约情况，供顾客端「就近预约」使用。
     *
     * 一次返回「门店 + 验光师 + 号源余量」，避免前端按门店逐个请求（N+1）。
     * 仍然只暴露三态：AVAILABLE / FULL，不返回 capacity 与 booked。
     */
    @GetMapping("/availability")
    public R<List<Map<String, Object>>> availability(@RequestParam String date) {
        LocalDate workDate;
        try {
            workDate = LocalDate.parse(date);
        } catch (Exception e) {
            return R.fail("日期格式应为 yyyy-MM-dd");
        }

        List<Store> stores = storeMapper.selectList(
                Wrappers.<Store>lambdaQuery().eq(Store::getStatus, 1).orderByAsc(Store::getId));
        if (stores.isEmpty()) {
            return R.ok(List.of());
        }

        List<Optometrist> optometrists = optometristMapper.selectList(
                Wrappers.<Optometrist>lambdaQuery().eq(Optometrist::getStatus, 1));
        Map<Long, List<Optometrist>> peopleByStore = optometrists.stream()
                .filter(o -> o.getStoreId() != null)
                .collect(java.util.stream.Collectors.groupingBy(Optometrist::getStoreId));
        Map<Long, Optometrist> peopleById = optometrists.stream()
                .collect(java.util.stream.Collectors.toMap(Optometrist::getId, o -> o, (a, b) -> a));

        List<ScheduleSlot> slots = slotMapper.selectList(
                Wrappers.<ScheduleSlot>lambdaQuery()
                        .eq(ScheduleSlot::getWorkDate, workDate)
                        .eq(ScheduleSlot::getStatus, 1)
                        .orderByAsc(ScheduleSlot::getStartTime));
        Map<Long, List<ScheduleSlot>> slotsByStore = new HashMap<>();
        for (ScheduleSlot slot : slots) {
            Optometrist person = peopleById.get(slot.getOptometristId());
            if (person == null || person.getStoreId() == null) {
                continue;
            }
            slotsByStore.computeIfAbsent(person.getStoreId(), k -> new ArrayList<>()).add(slot);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Store store : stores) {
            List<Optometrist> people = peopleByStore.getOrDefault(store.getId(), List.of());
            List<ScheduleSlot> storeSlots = slotsByStore.getOrDefault(store.getId(), List.of());

            List<Map<String, Object>> slotViews = new ArrayList<>();
            Map<String, Object> earliest = null;
            int available = 0;
            for (ScheduleSlot slot : storeSlots) {
                boolean free = capacityLeft(slot) > 0 && slot.getStartTime() != null
                        && workDate.atTime(slot.getStartTime()).isAfter(LocalDateTime.now());
                if (free) {
                    available++;
                }
                Optometrist person = peopleById.get(slot.getOptometristId());
                Map<String, Object> view = new LinkedHashMap<>();
                view.put("slotId", slot.getId());
                view.put("optometristId", slot.getOptometristId());
                view.put("optometristName", person == null ? "" : nvl(person.getName()));
                view.put("title", person == null ? "" : nvl(person.getTitle()));
                view.put("startTime", slot.getStartTime() == null ? "" : slot.getStartTime().toString());
                view.put("endTime", slot.getEndTime() == null ? "" : slot.getEndTime().toString());
                view.put("state", free ? "AVAILABLE" : "FULL");
                slotViews.add(view);

                if (free && earliest == null) {
                    earliest = view;
                }
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("storeId", store.getId());
            row.put("storeName", nvl(store.getName()));
            row.put("city", nvl(store.getCity()));
            row.put("address", nvl(store.getAddress()));
            row.put("phone", nvl(store.getPhone()));
            row.put("businessHours", nvl(store.getBusinessHours()));
            row.put("longitude", store.getLongitude());
            row.put("latitude", store.getLatitude());
            row.put("optometrists", people.stream().map(o -> Map.<String, Object>of(
                    "id", o.getId(),
                    "name", nvl(o.getName()),
                    "title", nvl(o.getTitle())
            )).toList());
            row.put("slots", slotViews);
            row.put("availableCount", available);
            row.put("remaining", available); // 兼容旧版顾客首页，单位为时段数
            row.put("earliest", earliest);
            result.add(row);
        }
        return R.ok(result);
    }

    private int capacityLeft(ScheduleSlot slot) {
        int capacity = slot.getCapacity() == null ? 0 : slot.getCapacity();
        int booked = slot.getBooked() == null ? 0 : slot.getBooked();
        return capacity - booked;
    }

    private Map<String, Object> storeView(Store s) {
        return Map.of(
                "id", s.getId(),
                "name", nvl(s.getName()),
                "city", nvl(s.getCity()),
                "address", nvl(s.getAddress()),
                "phone", nvl(s.getPhone()),
                "businessHours", nvl(s.getBusinessHours()),
                "longitude", s.getLongitude() == null ? "" : s.getLongitude(),
                "latitude", s.getLatitude() == null ? "" : s.getLatitude()
        );
    }

    private String nvl(String v) {
        return v == null ? "" : v;
    }
}
