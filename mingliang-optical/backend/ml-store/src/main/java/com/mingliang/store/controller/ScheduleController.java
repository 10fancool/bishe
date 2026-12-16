package com.mingliang.store.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.store.dto.SlotBatchDTO;
import com.mingliang.store.service.ScheduleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/store/slots")
@RequiredArgsConstructor
public class ScheduleController {

    private final ScheduleService scheduleService;

    @GetMapping("/recent-template")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<SlotBatchDTO.Template>> recentTemplate(@RequestParam Long storeId, @RequestParam Long optometristId) {
        return R.ok(scheduleService.recentTemplate(storeId, optometristId));
    }

    /** 批量生成号源 */
    @PostMapping("/batch")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Map<String, Object>> batch(@Valid @RequestBody SlotBatchDTO dto) {
        return R.ok(scheduleService.batchCreate(dto));
    }

    /** 号源统计视图（只读）：总量 + 按日期分组 + 按验光师分组 */
    @GetMapping("/summary")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<com.mingliang.store.vo.SlotSummaryVO> summary(
            @RequestParam(required = false) String dateFrom,
            @RequestParam(required = false) String dateTo,
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) Long optometristId) {
        java.time.LocalDate from = dateFrom == null || dateFrom.isBlank()
                ? java.time.LocalDate.now()
                : com.mingliang.common.util.DateUtils.parseDate(dateFrom, "开始日期");
        java.time.LocalDate to = dateTo == null || dateTo.isBlank()
                ? from.plusDays(6)
                : com.mingliang.common.util.DateUtils.parseDate(dateTo, "结束日期");
        return R.ok(scheduleService.summary(from, to, storeId, optometristId));
    }

    /** 删除号源（已有预约不许删） */
    @DeleteMapping("/{id}")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> delete(@PathVariable Long id) {
        scheduleService.delete(id);
        return R.ok();
    }
}
