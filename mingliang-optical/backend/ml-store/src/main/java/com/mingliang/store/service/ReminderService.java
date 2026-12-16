package com.mingliang.store.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.result.R;
import com.mingliang.store.client.NotifyClient;
import com.mingliang.store.entity.Appointment;
import com.mingliang.store.entity.OptometryRecord;
import com.mingliang.store.mapper.AppointmentMapper;
import com.mingliang.store.mapper.OptometryRecordMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReminderService {

    private final AppointmentMapper appointmentMapper;
    private final OptometryRecordMapper optometryRecordMapper;
    private final NotifyClient notifyClient;
    private final AuditReporter auditReporter;

    @Scheduled(initialDelayString = "${ml.reminder.initial-delay-ms:60000}",
            fixedDelayString = "${ml.reminder.interval-ms:21600000}")
    public void scheduledRun() {
        try {
            runNow();
        } catch (Exception e) {
            log.warn("提醒任务执行失败，将在下一轮重试: {}", e.getMessage());
        }
    }

    public Map<String, Integer> runNow() {
        return Map.of(
                "appointment", appointmentReminders(),
                "followup", followUpReminders(),
                "rxReviewOverdue", reviewOverdueEscalations()
        );
    }

    /**
     * 高风险处方超过 24 小时仍未复核：写审计供总部督办。
     * 只扫描 24～30 小时窗口，配合 6 小时调度，避免同一单反复写入。
     */
    private int reviewOverdueEscalations() {
        LocalDateTime now = LocalDateTime.now();
        List<OptometryRecord> records = optometryRecordMapper.selectList(
                Wrappers.<OptometryRecord>lambdaQuery()
                        .eq(OptometryRecord::getReviewStatus, "PENDING")
                        .and(q -> q.isNull(OptometryRecord::getFormStatus)
                                .or().eq(OptometryRecord::getFormStatus, "SUBMITTED"))
                        .between(OptometryRecord::getCreateTime, now.minusHours(30), now.minusHours(24))
                        .orderByAsc(OptometryRecord::getId)
                        .last("limit 200"));
        for (OptometryRecord record : records) {
            auditReporter.report("RX_REVIEW_OVERDUE",
                    "验光单 " + record.getRecordNo() + " 超过 24 小时未复核，门店 "
                            + record.getStoreId());
        }
        return records.size();
    }

    private int appointmentReminders() {
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        LocalDate tomorrow = today.plusDays(1);
        List<Appointment> appointments = appointmentMapper.selectList(
                Wrappers.<Appointment>lambdaQuery()
                        .eq(Appointment::getStatus, "BOOKED")
                        .between(Appointment::getAppointDate, today, tomorrow)
                        .orderByAsc(Appointment::getAppointDate)
                        .orderByAsc(Appointment::getStartTime)
                        .last("limit 200"));
        int sent = 0;
        for (Appointment appointment : appointments) {
            if (appointment.getAppointDate().equals(today)
                    && appointment.getStartTime().isBefore(now.plusHours(1).toLocalTime())) {
                continue;
            }
            String when = appointment.getAppointDate().getMonthValue()
                    + " 月 " + appointment.getAppointDate().getDayOfMonth() + " 日 "
                    + appointment.getStartTime();
            String content = "预约号 " + appointment.getAppointmentNo()
                    + " 的验光时间为 " + when
                    + "。请提前 10 分钟到店；如需调整，请在顾客中心改期或取消。";
            if (push(appointment.getMemberId(), "验光预约提醒", content,
                    "APPOINTMENT", appointment.getAppointmentNo() + ":REMIND")) {
                sent++;
            }
        }
        return sent;
    }

    private int followUpReminders() {
        LocalDate deadline = LocalDate.now().minusDays(330);
        List<OptometryRecord> records = optometryRecordMapper.selectList(
                Wrappers.<OptometryRecord>lambdaQuery()
                        .and(q -> q.isNull(OptometryRecord::getFormStatus)
                                .or().eq(OptometryRecord::getFormStatus, "SUBMITTED"))
                        .orderByDesc(OptometryRecord::getExamDate)
                        .last("limit 1000"));
        Set<Long> seenMembers = new HashSet<>();
        int sent = 0;
        for (OptometryRecord record : records) {
            if (!seenMembers.add(record.getMemberId())) {
                continue;
            }
            if (record.getExamDate().isAfter(deadline)) {
                continue;
            }
            String content = "最近一次验光日期为 " + record.getExamDate()
                    + "，建议进行屈光复查。可在顾客中心选择门店和验光师预约。";
            if (push(record.getMemberId(), "屈光复查提醒", content, "APPOINTMENT",
                    "FOLLOWUP:" + record.getMemberId() + ":"
                            + YearMonth.now().toString())) {
                sent++;
            }
        }
        return sent;
    }

    private boolean push(Long memberId, String title, String content,
                         String type, String bizNo) {
        try {
            R<Void> result = notifyClient.push(
                    new NotifyClient.InternalNotifyDTO(memberId, title, content, type, bizNo));
            return result != null && result.getCode() == 0;
        } catch (Exception e) {
            log.warn("提醒推送失败 memberId={}, title={}, reason={}",
                    memberId, title, e.getMessage());
            return false;
        }
    }
}
