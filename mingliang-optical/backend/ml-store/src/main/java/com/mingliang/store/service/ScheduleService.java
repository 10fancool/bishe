package com.mingliang.store.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.store.dto.SlotBatchDTO;
import com.mingliang.store.entity.Optometrist;
import com.mingliang.store.entity.ScheduleSlot;
import com.mingliang.store.entity.Store;
import com.mingliang.store.mapper.OptometristMapper;
import com.mingliang.store.mapper.ScheduleSlotMapper;
import com.mingliang.store.mapper.StoreMapper;
import com.mingliang.store.vo.SlotSummaryVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleService {

    private final ScheduleSlotMapper slotMapper;
    private final OptometristMapper optometristMapper;
    private final StoreMapper storeMapper;
    private final AuditReporter auditReporter;

    public List<SlotBatchDTO.Template> recentTemplate(Long storeId, Long optometristId) {
        CurrentUserGuard.checkStore(storeId);
        var query = Wrappers.<ScheduleSlot>lambdaQuery()
                .eq(ScheduleSlot::getStoreId, storeId)
                .eq(ScheduleSlot::getOptometristId, optometristId)
                .eq(ScheduleSlot::getStatus, 1);
        var recent = slotMapper.selectList(query.clone()
                .le(ScheduleSlot::getWorkDate, LocalDate.now())
                .orderByDesc(ScheduleSlot::getWorkDate).last("LIMIT 1"));
        if (recent.isEmpty()) return List.of();
        return slotMapper.selectList(query.eq(ScheduleSlot::getWorkDate, recent.get(0).getWorkDate())
                        .orderByAsc(ScheduleSlot::getStartTime)).stream()
                .map(slot -> new SlotBatchDTO.Template(slot.getStartTime().toString(), slot.getEndTime().toString(), slot.getCapacity()))
                .toList();
    }

    /**
     * 批量生成号源。唯一索引 uk_opt_date_time 会挡重复，
     * 冲突的行跳过并计入 skipped，不整体失败。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> batchCreate(SlotBatchDTO dto) {
        CurrentUserGuard.checkStore(dto.storeId());

        // 验光师必须归属该门店：只校验 storeId 会让号源错挂到别家门店的验光师，
        // 顾客预约后到店无人接诊，排班统计也会串店。
        Optometrist optometrist = optometristMapper.selectById(dto.optometristId());
        if (optometrist == null || !dto.storeId().equals(optometrist.getStoreId())) {
            throw new BizException("验光师不属于该门店，不能生成号源");
        }
        if (optometrist.getStatus() != null && optometrist.getStatus() == 0) {
            throw new BizException("该验光师已离职/停用，不能生成号源");
        }

        if (dto.dateFrom().isAfter(dto.dateTo())) {
            throw new BizException("开始日期不能晚于结束日期");
        }
        if (dto.dateFrom().plusDays(59).isBefore(dto.dateTo())) {
            throw new BizException("一次最多生成 60 天的号源");
        }

        int created = 0;
        int skipped = 0;

        for (LocalDate date = dto.dateFrom(); !date.isAfter(dto.dateTo()); date = date.plusDays(1)) {
            for (SlotBatchDTO.Template t : dto.templates()) {
                ScheduleSlot slot = new ScheduleSlot();
                slot.setStoreId(dto.storeId());
                slot.setOptometristId(dto.optometristId());
                slot.setWorkDate(date);
                slot.setStartTime(parseTime(t.startTime()));
                slot.setEndTime(parseTime(t.endTime()));
                if (!slot.getStartTime().isBefore(slot.getEndTime())) {
                    throw new BizException(400, "结束时间必须晚于开始时间");
                }
                slot.setCapacity(t.capacity() == null ? 1 : t.capacity());
                slot.setBooked(0);
                slot.setStatus(1);
                try {
                    slotMapper.insert(slot);
                    created++;
                } catch (DuplicateKeyException e) {
                    skipped++;
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("skipped", skipped);
        auditReporter.report("SCHEDULE_BATCH",
                "门店 " + dto.storeId() + " 验光师 " + dto.optometristId()
                        + " 生成号源 " + created + " 个，跳过 " + skipped + " 个");
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        ScheduleSlot slot = slotMapper.selectById(id);
        if (slot == null) {
            throw new BizException("号源不存在");
        }
        CurrentUserGuard.checkStore(slot.getStoreId());
        if (slot.getBooked() != null && slot.getBooked() > 0) {
            throw new BizException("该时段已有预约，不能删除");
        }
        if (slotMapper.delete(Wrappers.<ScheduleSlot>lambdaQuery()
                .eq(ScheduleSlot::getId, id).eq(ScheduleSlot::getBooked, 0)) != 1) {
            throw new BizException(409, "号源已变化，请刷新后重试");
        }
        auditReporter.report("SCHEDULE_DELETE",
                "删除号源 #" + id + "，门店 " + slot.getStoreId()
                        + "，验光师 " + slot.getOptometristId()
                        + "，日期 " + slot.getWorkDate() + " " + slot.getStartTime());
    }

    /**
     * 号源统计视图（只读）：总量 + 按日期分组 + 按验光师分组。
     * storeId 为空时表示全部门店（仅总部/管理员允许）；门店岗位强制本店。
     * 只统计未来的号源才有业务意义，日期区间由前端传入（默认未来 7 天）。
     */
    public SlotSummaryVO summary(LocalDate dateFrom, LocalDate dateTo,
                                 Long storeId, Long optometristId) {
        if (dateFrom == null || dateTo == null || dateFrom.isAfter(dateTo)) {
            throw new BizException("日期区间不合法");
        }
        if (dateFrom.plusDays(90).isBefore(dateTo)) {
            throw new BizException("一次最多统计 90 天");
        }
        Long scopedStore = CurrentUserGuard.resolveStore(storeId);

        List<ScheduleSlot> slots = slotMapper.selectList(
                Wrappers.<ScheduleSlot>lambdaQuery()
                        .ge(ScheduleSlot::getWorkDate, dateFrom)
                        .le(ScheduleSlot::getWorkDate, dateTo)
                        .eq(ScheduleSlot::getStatus, 1)
                        .eq(scopedStore != null, ScheduleSlot::getStoreId, scopedStore)
                        .eq(optometristId != null, ScheduleSlot::getOptometristId, optometristId)
                        .orderByAsc(ScheduleSlot::getWorkDate)
                        .orderByAsc(ScheduleSlot::getOptometristId)
                        .orderByAsc(ScheduleSlot::getStartTime));

        Map<Long, String> optometristNames = optometristMapper.selectList(null).stream()
                .collect(Collectors.toMap(Optometrist::getId, Optometrist::getName, (a, b) -> a));
        Map<Long, String> storeNames = storeMapper.selectList(null).stream()
                .collect(Collectors.toMap(Store::getId, Store::getName, (a, b) -> a));

        return SlotSummaryAssembler.build(slots, optometristNames, storeNames,
                dateFrom, dateTo, scopedStore);
    }

    private LocalTime parseTime(String time) {
        try {
            return LocalTime.parse(time.length() == 5 ? time + ":00" : time);
        } catch (Exception e) {
            throw new BizException("时间格式不正确: " + time + "，应为 HH:mm");
        }
    }
}
