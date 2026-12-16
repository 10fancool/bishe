package com.mingliang.store.service;

import org.springframework.dao.DuplicateKeyException;
import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.exception.BizException;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.store.client.MemberScopeGuard;
import com.mingliang.store.dto.AppointmentDTO;
import com.mingliang.store.dto.AppointmentRescheduleDTO;
import com.mingliang.store.entity.Appointment;
import com.mingliang.store.entity.AppointmentChange;
import com.mingliang.store.entity.ScheduleSlot;
import com.mingliang.store.mapper.AppointmentChangeMapper;
import com.mingliang.store.mapper.AppointmentMapper;
import com.mingliang.store.mapper.ScheduleSlotMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class AppointmentService {

    private final AppointmentMapper appointmentMapper;
    private final ScheduleSlotMapper slotMapper;
    private final AppointmentChangeMapper changeMapper;
    private final AuditReporter auditReporter;
    private final MemberScopeGuard memberScopeGuard;

    /**
     * 创建预约。
     * 并发安全依赖 schedule_slot 的条件更新（booked < capacity），
     * 不需要额外的分布式锁。
     */
    @Transactional(rollbackFor = Exception.class)
    public Appointment create(AppointmentDTO dto) {
        if (dto.requestId() != null && !dto.requestId().isBlank()) {
            Appointment existing = appointmentMapper.selectOne(
                    Wrappers.<Appointment>lambdaQuery()
                            .eq(Appointment::getRequestId, dto.requestId())
                            .last("limit 1"));
            if (existing != null) {
                checkAccess(existing);
                Long operatorId = currentUserId();
                if (!existing.getMemberId().equals(dto.memberId()) || !existing.getSlotId().equals(dto.slotId())
                        || (operatorId != null && existing.getOperatorUserId() != null
                        && !existing.getOperatorUserId().equals(operatorId))) {
                    throw new BizException(409, "请求号已被其他预约使用");
                }
                return existing;
            }
        }

        ScheduleSlot slot = slotMapper.selectById(dto.slotId());
        if (slot == null) {
            throw new BizException("号源不存在");
        }
        if (!slot.getOptometristId().equals(dto.optometristId())) {
            throw new BizException("号源与验光师不匹配");
        }
        if (!slot.getStoreId().equals(dto.storeId())) {
            throw new BizException("号源与门店不匹配");
        }
        assertSlotBookable(slot);

        if (CurrentUserGuard.isConsumer()) {
            CurrentUserGuard.checkMember(dto.memberId());
        } else {
            CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);
            CurrentUserGuard.checkStore(slot.getStoreId());
            if (dto.delegationReason() == null || dto.delegationReason().isBlank()) {
                throw new BizException("员工代客预约必须填写委托依据");
            }
            // 员工代客：会员必须归本店或尚未开卡
            memberScopeGuard.checkServiceable(dto.memberId(), slot.getStoreId());
        }

        if (slotMapper.book(dto.slotId()) == 0) {
            throw new BizException("该时段已约满，请换个时间");
        }

        Appointment appointment = new Appointment();
        appointment.setAppointmentNo(generateNo());
        appointment.setMemberId(dto.memberId());
        appointment.setStoreId(slot.getStoreId());
        appointment.setOptometristId(dto.optometristId());
        appointment.setSlotId(dto.slotId());
        appointment.setAppointDate(slot.getWorkDate());
        appointment.setStartTime(slot.getStartTime());
        appointment.setStatus("BOOKED");
        appointment.setOperatorUserId(currentUserId());
        appointment.setOperatorName(operatorName());
        appointment.setDelegationReason(CurrentUserGuard.isConsumer()
                ? "顾客本人办理" : dto.delegationReason().trim());
        appointment.setRequestId(dto.requestId());
        if (dto.source() != null && !dto.source().isBlank()) {
            String source = dto.source().trim().toUpperCase();
            if (!java.util.List.of("AGENT", "CUSTOMER", "CONSOLE").contains(source)) {
                throw new BizException(400, "不支持的预约来源");
            }
            appointment.setSource(source);
        }
        appointment.setVersion(0);
        appointment.setUpdateTime(LocalDateTime.now());
        try {
            appointmentMapper.insert(appointment);
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "该时段已有预约或请求号重复，请刷新预约记录");
        }
        return appointment;
    }

    /** 智能顾问确认后提交的预约数，用于转化统计。 */
    public long agentConversions(LocalDate from, LocalDate to) {
        return appointmentMapper.selectCount(Wrappers.<Appointment>lambdaQuery()
                .eq(Appointment::getSource, "AGENT")
                .ge(Appointment::getCreateTime, from.atStartOfDay())
                .lt(Appointment::getCreateTime, to.plusDays(1).atStartOfDay()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long id, Long memberId) {
        Appointment appointment = appointmentMapper.selectById(id);
        if (appointment == null) {
            throw new BizException("预约不存在");
        }
        if (CurrentUserGuard.isConsumer()) {
            CurrentUserGuard.checkMember(appointment.getMemberId());
        } else {
            CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);
            CurrentUserGuard.checkStore(appointment.getStoreId());
        }
        if (memberId != null && !memberId.equals(appointment.getMemberId())) {
            throw new BizException(403, "预约会员与请求参数不一致");
        }
        if (!"BOOKED".equals(appointment.getStatus())) {
            throw new BizException("当前状态不可取消");
        }

        Appointment update = new Appointment();
        update.setId(id);
        update.setStatus("CANCELLED");
        update.setOperatorUserId(currentUserId());
        update.setOperatorName(operatorName());
        update.setUpdateTime(LocalDateTime.now());
        updateStatus(appointment, update);
        if (slotMapper.release(appointment.getSlotId()) != 1) throw new BizException(409, "原号源已变化，请刷新");
        saveChange(appointment, appointment.getSlotId(), appointment.getAppointDate(),
                appointment.getStartTime(), "CANCEL", "顾客或门店取消预约",
                appointment.getVersion());
    }

    /**
     * 改期顺序：先占用新号源，再更新预约，最后释放旧号源。
     * 三步在同一数据库事务中，任何一步失败都会回滚，不会留下重复占号。
     */
    @Transactional(rollbackFor = Exception.class)
    public Appointment reschedule(Long id, AppointmentRescheduleDTO dto) {
        Appointment appointment = appointmentMapper.selectById(id);
        if (appointment == null) {
            throw new BizException("预约不存在");
        }
        checkAccess(appointment);
        if (!"BOOKED".equals(appointment.getStatus())) {
            throw new BizException("只有待就诊预约可以改期");
        }

        ScheduleSlot target = slotMapper.selectById(dto.slotId());
        if (target == null) {
            throw new BizException("新号源不存在");
        }
        if (!appointment.getStoreId().equals(target.getStoreId())) {
            throw new BizException("改期需选择原预约门店的号源");
        }
        if (appointment.getSlotId().equals(target.getId())) {
            throw new BizException("新旧时段相同，无需改期");
        }
        assertSlotBookable(target);

        if (slotMapper.book(target.getId()) == 0) {
            throw new BizException("新时段已约满，请选择其他时间");
        }

        int oldVersion = appointment.getVersion() == null ? 0 : appointment.getVersion();
        Appointment update = new Appointment();
        update.setOptometristId(target.getOptometristId());
        update.setSlotId(target.getId());
        update.setAppointDate(target.getWorkDate());
        update.setStartTime(target.getStartTime());
        update.setOperatorUserId(currentUserId());
        update.setOperatorName(operatorName());
        update.setVersion(oldVersion + 1);
        update.setUpdateTime(LocalDateTime.now());
        int changed;
        try {
            changed = appointmentMapper.update(update, Wrappers.<Appointment>lambdaUpdate()
                .eq(Appointment::getId, id)
                .eq(Appointment::getVersion, oldVersion)
                .eq(Appointment::getStatus, "BOOKED"));
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "该会员已预约目标时段");
        }
        if (changed == 0) {
            throw new BizException(409, "预约已被其他人更新，请刷新后重试");
        }

        if (slotMapper.release(appointment.getSlotId()) != 1) throw new BizException(409, "原号源已变化，请刷新");
        saveChange(appointment, target.getId(), target.getWorkDate(), target.getStartTime(),
                "RESCHEDULE", dto.reason(), oldVersion);

        appointment.setOptometristId(target.getOptometristId());
        appointment.setSlotId(target.getId());
        appointment.setAppointDate(target.getWorkDate());
        appointment.setStartTime(target.getStartTime());
        appointment.setVersion(oldVersion + 1);
        appointment.setOperatorUserId(currentUserId());
        appointment.setOperatorName(operatorName());
        return appointment;
    }

    /**
     * 号源是否还能约：日期已过、或当天时段已经过了，一律拒绝。
     *
     * 前端会把当天已过的时段置灰，但接口不能只靠前端——
     * 直接调接口约到"今天 09:00"这种过去的号，会把号源余量和经营报表都算错。
     */
    private void assertSlotBookable(ScheduleSlot slot) {
        LocalDate today = LocalDate.now();
        if (slot.getWorkDate().isBefore(today)) {
            throw new BizException("该日期已过，请选择今天或之后的日期");
        }
        if (slot.getWorkDate().isEqual(today) && !slot.getStartTime().isAfter(LocalTime.now())) {
            throw new BizException("该时段已过，请选择之后的时段");
        }
    }

    /** 到店核销：BOOKED → ARRIVED */
    @Transactional(rollbackFor = Exception.class)
    public void checkin(Long id) {
        Appointment appointment = appointmentMapper.selectById(id);
        if (appointment == null) {
            throw new BizException("预约不存在");
        }
        CurrentUserGuard.checkStore(appointment.getStoreId());
        if (!"BOOKED".equals(appointment.getStatus())) {
            throw new BizException("当前状态不可核销到店");
        }
        if (!LocalDate.now().equals(appointment.getAppointDate())) {
            throw new BizException(409, "仅限预约当日签到，请先改期");
        }

        Appointment update = new Appointment();
        update.setId(id);
        update.setStatus("ARRIVED");
        update.setOperatorUserId(currentUserId());
        update.setOperatorName(operatorName());
        update.setUpdateTime(LocalDateTime.now());
        updateStatus(appointment, update);
        auditReporter.report("APPOINTMENT_CHECKIN",
                "预约 " + appointment.getAppointmentNo() + " 到店核销");
    }

    /** 就诊完成：ARRIVED → FINISHED。 */
    @Transactional(rollbackFor = Exception.class)
    public void finish(Long id) {
        Appointment appointment = appointmentMapper.selectById(id);
        if (appointment == null) {
            throw new BizException("预约不存在");
        }
        CurrentUserGuard.checkStore(appointment.getStoreId());
        if (!"ARRIVED".equals(appointment.getStatus())) {
            throw new BizException("只有已到店预约可以完成");
        }
        Appointment update = new Appointment();
        update.setId(id);
        update.setStatus("FINISHED");
        update.setOperatorUserId(currentUserId());
        update.setOperatorName(operatorName());
        update.setUpdateTime(LocalDateTime.now());
        updateStatus(appointment, update);
        auditReporter.report("APPOINTMENT_FINISH",
                "预约 " + appointment.getAppointmentNo() + " 就诊完成");
    }

    /** 未到店：BOOKED / ARRIVED → NO_SHOW。 */
    @Transactional(rollbackFor = Exception.class)
    public void noShow(Long id) {
        Appointment appointment = appointmentMapper.selectById(id);
        if (appointment == null) {
            throw new BizException("预约不存在");
        }
        CurrentUserGuard.checkStore(appointment.getStoreId());
        if (!"BOOKED".equals(appointment.getStatus()) && !"ARRIVED".equals(appointment.getStatus())) {
            throw new BizException("当前状态不可标记未到店");
        }
        Appointment update = new Appointment();
        update.setId(id);
        update.setStatus("NO_SHOW");
        update.setOperatorUserId(currentUserId());
        update.setOperatorName(operatorName());
        update.setUpdateTime(LocalDateTime.now());
        updateStatus(appointment, update);
        auditReporter.report("APPOINTMENT_NO_SHOW",
                "预约 " + appointment.getAppointmentNo() + " 标记未到店");
    }

    private void updateStatus(Appointment original, Appointment patch) {
        patch.setVersion(original.getVersion() + 1);
        int rows = appointmentMapper.update(patch, Wrappers.<Appointment>lambdaUpdate()
                .eq(Appointment::getId, original.getId())
                .eq(Appointment::getVersion, original.getVersion())
                .eq(Appointment::getStatus, original.getStatus()));
        if (rows != 1) throw new BizException(409, "预约已被更新，请刷新后重试");
    }

    private String generateNo() {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        int rand = ThreadLocalRandom.current().nextInt(100000, 999999);
        return "AP" + date + rand;
    }

    private void checkAccess(Appointment appointment) {
        if (CurrentUserGuard.isConsumer()) {
            CurrentUserGuard.checkMember(appointment.getMemberId());
        } else {
            CurrentUserGuard.requireAnyRole(SALES, STORE_MGR, HQ_OPS, SYS_ADMIN);
            CurrentUserGuard.checkStore(appointment.getStoreId());
        }
    }

    private void saveChange(Appointment appointment, Long toSlotId,
                            java.time.LocalDate toDate, java.time.LocalTime toStart,
                            String type, String reason, int version) {
        AppointmentChange change = new AppointmentChange();
        change.setAppointmentId(appointment.getId());
        change.setAppointmentNo(appointment.getAppointmentNo());
        change.setMemberId(appointment.getMemberId());
        change.setStoreId(appointment.getStoreId());
        change.setFromSlotId(appointment.getSlotId());
        change.setFromDate(appointment.getAppointDate());
        change.setFromStartTime(appointment.getStartTime());
        change.setToSlotId(toSlotId);
        change.setToDate(toDate);
        change.setToStartTime(toStart);
        change.setChangeType(type);
        change.setReason(reason == null || reason.isBlank()
                ? ("RESCHEDULE".equals(type) ? "预约改期" : reason)
                : reason);
        change.setOperatorUserId(currentUserId());
        change.setOperatorName(operatorName());
        changeMapper.insert(change);
    }

    private Long currentUserId() {
        return UserContext.userId();
    }

    private String operatorName() {
        String username = UserContext.username();
        return username == null || "null".equals(username) ? "system" : username;
    }
}
