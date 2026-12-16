package com.mingliang.store.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.common.util.DateUtils;
import com.mingliang.store.dto.AppointmentDTO;
import com.mingliang.store.dto.AppointmentRescheduleDTO;
import com.mingliang.store.entity.Appointment;
import com.mingliang.store.mapper.AppointmentMapper;
import com.mingliang.store.service.AppointmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/store/appointments")
@RequiredArgsConstructor
public class AppointmentController {

    private final AppointmentService appointmentService;
    private final AppointmentMapper appointmentMapper;

    @GetMapping("/ready-for-exam")
    @RequireRole({OPTOMETRY})
    public R<PageResult<Appointment>> readyForExam(@RequestParam(required = false) String appointmentNo,
                                                    @RequestParam(defaultValue = "1") Integer page,
                                                    @RequestParam(defaultValue = "10") Integer size) {
        Long store = CurrentUserGuard.resolveStore(null);
        LocalDate today = LocalDate.now();
        var pending = appointmentMapper.selectPage(new Page<>(PageQuery.page(page), PageQuery.size(size)),
                Wrappers.<Appointment>lambdaQuery()
                        .eq(Appointment::getAppointDate, today)
                        .eq(Appointment::getStatus, "ARRIVED")
                        .eq(appointmentNo != null && !appointmentNo.isBlank(), Appointment::getAppointmentNo, appointmentNo)
                        .eq(Appointment::getStoreId, store)
                        .exists("SELECT 1 FROM optometrist o WHERE o.id=appointment.optometrist_id AND o.user_id={0} AND o.status=1",
                                UserContext.userId())
                        .orderByAsc(Appointment::getStartTime));
        return R.ok(PageResult.of(pending.getTotal(), pending.getRecords()));
    }

    public record VisitMetrics(long appointments, long attended) {}

    @GetMapping("/visit-metrics")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<VisitMetrics> visitMetrics(@RequestParam String dateFrom, @RequestParam String dateTo) {
        LocalDate from = DateUtils.parseDate(dateFrom, "开始日期");
        LocalDate to = DateUtils.parseDate(dateTo, "结束日期");
        if (from.isAfter(to)) throw new BizException(400, "开始日期不能晚于结束日期");
        LocalDate lastElapsedDay = LocalDate.now().minusDays(1);
        if (to.isAfter(lastElapsedDay)) to = lastElapsedDay;
        if (from.isAfter(to)) return R.ok(new VisitMetrics(0, 0));
        Long store = CurrentUserGuard.resolveStore(null);
        var query = Wrappers.<Appointment>lambdaQuery()
                .eq(store != null, Appointment::getStoreId, store)
                .between(Appointment::getAppointDate, from, to)
                .in(Appointment::getStatus, "BOOKED", "ARRIVED", "FINISHED", "NO_SHOW");
        long appointments = appointmentMapper.selectCount(query);
        long visited = appointmentMapper.selectCount(query.in(Appointment::getStatus, "ARRIVED", "FINISHED"));
        return R.ok(new VisitMetrics(appointments, visited));
    }

    @PostMapping
    public R<Appointment> create(@Valid @RequestBody AppointmentDTO dto) {
        return R.ok(appointmentService.create(dto));
    }

    /** 智能顾问转化统计：仅服务间内部调用。 */
    @GetMapping("/agent-conversions")
    public R<Long> agentConversions(@RequestParam String dateFrom, @RequestParam String dateTo) {
        CurrentUserGuard.requireInternal();
        return R.ok(appointmentService.agentConversions(
                DateUtils.parseDate(dateFrom, "开始日期"), DateUtils.parseDate(dateTo, "结束日期")));
    }

    @GetMapping("/my")
    @RequireRole({CONSUMER})
    public R<?> my(@RequestParam Long memberId,
                   @RequestParam(required = false) Integer page,
                   @RequestParam(required = false) Integer size) {
        CurrentUserGuard.checkMember(memberId);
        var query = Wrappers.<Appointment>lambdaQuery()
                .eq(Appointment::getMemberId, memberId)
                .orderByDesc(Appointment::getCreateTime);
        if (page != null) {
            Page<Appointment> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
            Page<Appointment> result = appointmentMapper.selectPage(p, query);
            return R.ok(PageResult.of(result.getTotal(), result.getRecords()));
        }
        return R.ok(appointmentMapper.selectList(query));
    }

    /** 后台预约列表：带 page 参数时分页返回，避免预约量大时一次性全量。 */
    @GetMapping
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> list(@RequestParam(required = false) String date,
                     @RequestParam(required = false) String status,
                     @RequestParam(required = false) String appointmentNo,
                     @RequestParam(required = false) Long storeId,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        Long scopedStore = CurrentUserGuard.resolveStore(storeId);

        var query = Wrappers.<Appointment>lambdaQuery()
                .eq(date != null && !date.isBlank(), Appointment::getAppointDate,
                        date == null || date.isBlank() ? null : DateUtils.parseDate(date, "预约日期"))
                .eq(status != null && !status.isBlank(), Appointment::getStatus, status)
                .eq(appointmentNo != null && !appointmentNo.isBlank(), Appointment::getAppointmentNo, appointmentNo)
                .eq(scopedStore != null, Appointment::getStoreId, scopedStore)
                .orderByDesc(Appointment::getAppointDate)
                .orderByAsc(Appointment::getStartTime);

        if (page != null) {
            Page<Appointment> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
            Page<Appointment> result = appointmentMapper.selectPage(p, query);
            return R.ok(PageResult.of(result.getTotal(), result.getRecords()));
        }
        return R.ok(appointmentMapper.selectList(query));
    }

    /** 到店核销：BOOKED → ARRIVED */
    @PostMapping("/{id}/checkin")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> checkin(@PathVariable Long id) {
        appointmentService.checkin(id);
        return R.ok();
    }

    /** 就诊完成：ARRIVED → FINISHED */
    @PostMapping("/{id}/finish")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> finish(@PathVariable Long id) {
        appointmentService.finish(id);
        return R.ok();
    }

    /** 标记未到店：BOOKED/ARRIVED → NO_SHOW */
    @PostMapping("/{id}/no-show")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> noShow(@PathVariable Long id) {
        appointmentService.noShow(id);
        return R.ok();
    }

    @PostMapping("/{id}/cancel")
    public R<Void> cancel(@PathVariable Long id, @RequestParam(required = false) Long memberId) {
        appointmentService.cancel(id, memberId);
        return R.ok();
    }

    @PostMapping("/{id}/reschedule")
    public R<Appointment> reschedule(@PathVariable Long id,
                                     @Valid @RequestBody AppointmentRescheduleDTO dto) {
        return R.ok(appointmentService.reschedule(id, dto));
    }
}
