package com.mingliang.trade.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.trade.dto.NotifyPreferenceDTO;
import com.mingliang.trade.entity.NotifyMessage;
import com.mingliang.trade.entity.NotifyOutbox;
import com.mingliang.trade.entity.NotifyPreference;
import com.mingliang.trade.mapper.NotifyMessageMapper;
import com.mingliang.trade.mapper.NotifyPreferenceMapper;
import com.mingliang.trade.mapper.NotifyOutboxMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotifyService {

    private final NotifyMessageMapper notifyMessageMapper;
    private final NotifyPreferenceMapper notifyPreferenceMapper;
    private final NotifyOutboxMapper notifyOutboxMapper;

    public void push(Long memberId, String title, String content, String type, String bizNo) {
        if (memberId == null) {
            return;
        }
        if (!deliveryEnabled(memberId, type)) {
            return;
        }
        NotifyMessage message = new NotifyMessage();
        message.setMemberId(memberId);
        message.setTitle(title);
        message.setContent(content);
        message.setType(type);
        message.setBizNo(bizNo);
        message.setDedupeKey(type + ":" + bizNo + ":" + title);
        message.setReadFlag(0);
        try {
            notifyMessageMapper.insert(message);
        } catch (DuplicateKeyException ignored) {
            // 同一支付/取镜事件被重复触发时保留第一条，读取接口仍可重复调用。
        } catch (RuntimeException e) {
            enqueue(message, e);
        }
    }

    /**
     * 员工通知：按门店 + 角色写入，员工端按自己的门店与角色读取。
     * 不依赖会员偏好；配送失败只记日志，不影响主流程。
     */
    public void pushStaff(Long storeId, List<String> roleCodes, String title,
                          String content, String type, String bizNo) {
        if (storeId == null || roleCodes == null || roleCodes.isEmpty()) {
            return;
        }
        for (String role : roleCodes.stream().distinct().toList()) {
            if (role == null || role.isBlank()) {
                continue;
            }
            NotifyMessage message = new NotifyMessage();
            message.setStoreId(storeId);
            message.setRoleCode(role);
            message.setTitle(title);
            message.setContent(content);
            message.setType(type);
            message.setBizNo(bizNo);
            message.setDedupeKey(type + ":" + bizNo + ":" + title + ":" + role);
            message.setReadFlag(0);
            try {
                notifyMessageMapper.insert(message);
            } catch (DuplicateKeyException ignored) {
                // 同一业务事件重复触发时保留第一条
            } catch (RuntimeException e) {
                log.warn("员工通知写入失败 storeId={}, role={}, bizNo={}: {}",
                        storeId, role, bizNo, e.getMessage());
            }
        }
    }

    public List<NotifyMessage> list(Long memberId) {
        return notifyMessageMapper.selectList(Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getMemberId, memberId)
                .orderByDesc(NotifyMessage::getId));
    }

    /** 站内信分页：消息量随时间增长，前端按页拉取。 */
    public PageResult<NotifyMessage> page(Long memberId, Integer page, Integer size) {
        Page<NotifyMessage> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<NotifyMessage> result = notifyMessageMapper.selectPage(p,
                Wrappers.<NotifyMessage>lambdaQuery()
                        .eq(NotifyMessage::getMemberId, memberId)
                        .orderByDesc(NotifyMessage::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    public long unread(Long memberId) {
        return notifyMessageMapper.selectCount(Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getMemberId, memberId)
                .eq(NotifyMessage::getReadFlag, 0));
    }

    public void markRead(Long memberId) {
        NotifyMessage update = new NotifyMessage();
        update.setReadFlag(1);
        notifyMessageMapper.update(update, Wrappers.<NotifyMessage>lambdaUpdate()
                .eq(NotifyMessage::getMemberId, memberId)
                .eq(NotifyMessage::getReadFlag, 0));
    }

    public void markRead(Long memberId, Long id) {
        NotifyMessage message = notifyMessageMapper.selectById(id);
        if (message == null || !memberId.equals(message.getMemberId())) {
            return;
        }
        NotifyMessage update = new NotifyMessage();
        update.setId(id);
        update.setReadFlag(1);
        notifyMessageMapper.updateById(update);
    }

    public PageResult<NotifyMessage> staffPage(Integer page, Integer size) {
        Page<NotifyMessage> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        Page<NotifyMessage> result = notifyMessageMapper.selectPage(p, staffQuery()
                .orderByDesc(NotifyMessage::getId));
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    public long staffUnread() {
        return notifyMessageMapper.selectCount(staffQuery().eq(NotifyMessage::getReadFlag, 0));
    }

    public void staffMarkRead() {
        NotifyMessage update = new NotifyMessage();
        update.setReadFlag(1);
        notifyMessageMapper.update(update, staffUpdateQuery());
    }

    public void staffMarkRead(Long id) {
        NotifyMessage message = notifyMessageMapper.selectById(id);
        if (message == null || message.getMemberId() != null) {
            return;
        }
        if (!CurrentUserGuard.isPrivileged()) {
            Long storeId = CurrentUserGuard.resolveStore(null);
            if (!storeId.equals(message.getStoreId())
                    || message.getRoleCode() == null
                    || !UserContext.roles().contains(message.getRoleCode())) {
                return;
            }
        }
        NotifyMessage update = new NotifyMessage();
        update.setId(id);
        update.setReadFlag(1);
        notifyMessageMapper.updateById(update);
    }

    private com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<NotifyMessage> staffQuery() {
        var query = Wrappers.<NotifyMessage>lambdaQuery()
                .isNull(NotifyMessage::getMemberId);
        if (!CurrentUserGuard.isPrivileged()) {
            Long storeId = CurrentUserGuard.resolveStore(null);
            query.eq(NotifyMessage::getStoreId, storeId);
            if (UserContext.roles().isEmpty()) {
                query.eq(NotifyMessage::getId, -1L);
            } else {
                query.in(NotifyMessage::getRoleCode, UserContext.roles());
            }
        }
        return query;
    }

    private com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<NotifyMessage> staffUpdateQuery() {
        var query = Wrappers.<NotifyMessage>lambdaUpdate()
                .isNull(NotifyMessage::getMemberId)
                .eq(NotifyMessage::getReadFlag, 0);
        if (!CurrentUserGuard.isPrivileged()) {
            Long storeId = CurrentUserGuard.resolveStore(null);
            query.eq(NotifyMessage::getStoreId, storeId);
            if (UserContext.roles().isEmpty()) {
                query.eq(NotifyMessage::getId, -1L);
            } else {
                query.in(NotifyMessage::getRoleCode, UserContext.roles());
            }
        }
        return query;
    }

    public NotifyPreference preferences(Long memberId) {
        NotifyPreference preference = notifyPreferenceMapper.selectOne(
                Wrappers.<NotifyPreference>lambdaQuery()
                        .eq(NotifyPreference::getMemberId, memberId)
                        .last("limit 1"));
        if (preference != null) {
            return preference;
        }
        NotifyPreference defaults = new NotifyPreference();
        defaults.setMemberId(memberId);
        defaults.setMarketingEnabled(false);
        defaults.setAppointmentReminderEnabled(true);
        return defaults;
    }

    public NotifyPreference savePreferences(Long memberId, NotifyPreferenceDTO dto) {
        NotifyPreference preference = notifyPreferenceMapper.selectOne(
                Wrappers.<NotifyPreference>lambdaQuery()
                        .eq(NotifyPreference::getMemberId, memberId)
                        .last("limit 1"));
        if (preference == null) {
            preference = new NotifyPreference();
            preference.setMemberId(memberId);
            preference.setMarketingEnabled(dto.marketingEnabled());
            preference.setAppointmentReminderEnabled(dto.appointmentReminderEnabled());
            notifyPreferenceMapper.insert(preference);
        } else {
            preference.setMarketingEnabled(dto.marketingEnabled());
            preference.setAppointmentReminderEnabled(dto.appointmentReminderEnabled());
            notifyPreferenceMapper.updateById(preference);
        }
        return preference;
    }

    private boolean deliveryEnabled(Long memberId, String type) {
        if (!"MARKETING".equals(type) && !"APPOINTMENT".equals(type)) {
            // 交易、取镜、调修、安全和积分结果属于必要通知，不受营销偏好影响。
            return true;
        }
        NotifyPreference preference = preferences(memberId);
        if ("MARKETING".equals(type)) {
            return Boolean.TRUE.equals(preference.getMarketingEnabled());
        }
        return Boolean.TRUE.equals(preference.getAppointmentReminderEnabled());
    }

    @Scheduled(fixedDelayString = "${ml.notify.retry-interval-ms:60000}")
    public void retryScheduled() {
        retryPending();
    }

    public int retryPending() {
        List<NotifyOutbox> pending = notifyOutboxMapper.selectList(
                Wrappers.<NotifyOutbox>lambdaQuery()
                        .eq(NotifyOutbox::getStatus, "PENDING")
                        .le(NotifyOutbox::getNextRetry, LocalDateTime.now())
                        .orderByAsc(NotifyOutbox::getId)
                        .last("limit 100"));
        int success = 0;
        for (NotifyOutbox outbox : pending) {
            try {
                NotifyMessage message = new NotifyMessage();
                message.setMemberId(outbox.getMemberId());
                message.setTitle(outbox.getTitle());
                message.setContent(outbox.getContent());
                message.setType(outbox.getType());
                message.setBizNo(outbox.getBizNo());
                message.setDedupeKey(outbox.getDedupeKey());
                message.setReadFlag(0);
                try {
                    notifyMessageMapper.insert(message);
                } catch (DuplicateKeyException ignored) {
                    // 已有发送结果，按成功处理。
                }
                outbox.setStatus("SENT");
                outbox.setLastError(null);
                outbox.setUpdateTime(LocalDateTime.now());
                notifyOutboxMapper.updateById(outbox);
                success++;
            } catch (Exception e) {
                int retries = outbox.getRetryCount() == null ? 0 : outbox.getRetryCount();
                retries++;
                outbox.setRetryCount(retries);
                outbox.setLastError(e.getMessage() == null ? e.getClass().getSimpleName()
                        : e.getMessage().substring(0, Math.min(200, e.getMessage().length())));
                outbox.setNextRetry(LocalDateTime.now().plusMinutes(Math.min(30, 1L << Math.min(retries, 5))));
                outbox.setUpdateTime(LocalDateTime.now());
                notifyOutboxMapper.updateById(outbox);
            }
        }
        return success;
    }

    private void enqueue(NotifyMessage message, Exception error) {
        try {
            NotifyOutbox outbox = new NotifyOutbox();
            outbox.setMemberId(message.getMemberId());
            outbox.setTitle(message.getTitle());
            outbox.setContent(message.getContent());
            outbox.setType(message.getType());
            outbox.setBizNo(message.getBizNo());
            outbox.setDedupeKey(message.getDedupeKey());
            outbox.setStatus("PENDING");
            outbox.setRetryCount(0);
            outbox.setNextRetry(LocalDateTime.now().plusMinutes(1));
            outbox.setLastError(error.getMessage() == null ? error.getClass().getSimpleName()
                    : error.getMessage().substring(0, Math.min(200, error.getMessage().length())));
            notifyOutboxMapper.insert(outbox);
        } catch (Exception enqueueError) {
            // 数据库整体不可用时只能记录错误，后续仍由原始业务调用重试。
        }
    }
}
