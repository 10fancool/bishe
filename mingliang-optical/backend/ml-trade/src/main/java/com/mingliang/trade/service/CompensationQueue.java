package com.mingliang.trade.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.trade.dto.StockBatchRequest;
import com.mingliang.trade.entity.OrderMain;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class CompensationQueue {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public enum Type { ABORT_CREATE, PAY, REFUND, RELEASE, EARN, REVERSE_USED, REVERSE_EARN }
    public record Payload(Long memberId, int points, StockBatchRequest stock, String operator) {}
    public record Job(long id, String no, Type type, Payload data) {}

    void put(String no, Type type, Long memberId, Integer points, StockBatchRequest stock) {
        String encoded;
        try {
            encoded = json.writeValueAsString(new Payload(memberId, points == null ? 0 : points, stock, UserContext.username()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("任务参数无法序列化", e);
        }
        String bizType = type == Type.REFUND ? "REFUND" : "ORDER";
        db.update("""
                INSERT INTO business_compensation(biz_no, biz_type, task_type, request_data, next_retry_time)
                VALUES(?,?,?,?,TIMESTAMPADD(SECOND,?,NOW(3)))
                """, no, bizType, type.name(), encoded, type == Type.ABORT_CREATE ? 120 : 0);
    }

    void closeGuard(String no) {
        int n = db.update("""
                DELETE FROM business_compensation
                WHERE biz_no=? AND task_type='ABORT_CREATE' AND status='PENDING'
                """, no);
        if (n != 1) throw new BizException(409, "下单请求已失效，请重新提交");
    }

    void reverseUsed(OrderMain order) {
        if (order.getPointsUsed() != null && order.getPointsUsed() > 0) {
            put(order.getOrderNo(), Type.REVERSE_USED, order.getMemberId(), order.getPointsUsed(), null);
        }
    }

    List<Long> due(String no) {
        if (no == null) {
            return db.queryForList("""
                    SELECT id FROM business_compensation
                    WHERE status='PENDING' AND next_retry_time<=NOW(3)
                    ORDER BY next_retry_time,id LIMIT 50
                    """, Long.class);
        }
        return db.queryForList("""
                SELECT id FROM business_compensation WHERE biz_no=? AND status='PENDING'
                AND (next_retry_time<=NOW(3) OR task_type='ABORT_CREATE') ORDER BY id
                """, Long.class, no);
    }

    Job lock(long id) {
        var jobs = db.query("""
                SELECT biz_no,task_type,request_data FROM business_compensation
                WHERE id=? AND status='PENDING' FOR UPDATE SKIP LOCKED
                """, (rs, n) -> {
            try {
                return new Job(id, rs.getString(1), Type.valueOf(rs.getString(2)),
                        json.readValue(rs.getString(3), Payload.class));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("任务参数损坏", e);
            }
        }, id);
        return jobs.isEmpty() ? null : jobs.get(0);
    }

    void done(long id) {
        db.update("UPDATE business_compensation SET status='DONE',error_message=NULL WHERE id=?", id);
    }

    void failed(long id, String message) {
        db.update("""
                UPDATE business_compensation SET error_message=LEFT(?,400),
                    status=IF(retry_count>=7,'MANUAL','PENDING'),
                    next_retry_time=TIMESTAMPADD(SECOND,LEAST(1800,10*POW(2,retry_count)),NOW(3)),
                    retry_count=retry_count+1
                WHERE id=? AND status='PENDING'
                """, message, id);
    }

    boolean busy(String no) {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM order_main WHERE order_no=? AND pending_action IS NOT NULL)",
                Boolean.class, no));
    }

    public List<Map<String, Object>> openTasks(long afterId) {
        return db.queryForList("""
                SELECT id,biz_no AS orderNo,biz_type AS bizType,task_type AS taskType,status,retry_count AS retryCount,
                       next_retry_time AS nextRetryTime,update_time AS updateTime
                FROM business_compensation WHERE status IN ('MANUAL','PENDING') AND id>?
                ORDER BY id LIMIT 100
                """, afterId);
    }

    public void requeue(long id) {
        int count = db.update("""
                UPDATE business_compensation SET status='PENDING',retry_count=0,next_retry_time=NOW(3)
                WHERE id=? AND status='MANUAL'
                """, id);
        if (count == 0) throw new BizException(409, "任务不存在或不需要人工重试");
    }
}
