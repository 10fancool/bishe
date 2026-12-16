package com.mingliang.inventory.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface StockReconciliationIssueMapper {

    @Insert("""
            INSERT INTO stock_reconciliation_issue(
                issue_key,issue_type,store_id,sku_id,order_no,detail,status,last_seen_at)
            VALUES(#{key},#{type},#{storeId},#{skuId},#{orderNo},#{detail},'OPEN',#{seenAt})
            ON DUPLICATE KEY UPDATE
                issue_type=VALUES(issue_type), store_id=VALUES(store_id), sku_id=VALUES(sku_id),
                order_no=VALUES(order_no), detail=VALUES(detail),
                status='OPEN', resolved_at=NULL, last_seen_at=VALUES(last_seen_at)
            """)
    void upsert(@Param("key") String key,
                @Param("type") String type,
                @Param("storeId") Long storeId,
                @Param("skuId") Long skuId,
                @Param("orderNo") String orderNo,
                @Param("detail") String detail,
                @Param("seenAt") LocalDateTime seenAt);

    @Update("""
            UPDATE stock_reconciliation_issue
            SET status='RESOLVED', resolved_at=#{at}
            WHERE status='OPEN' AND last_seen_at < #{at}
            """)
    int resolveStale(@Param("at") LocalDateTime at);

    @Select("""
            <script>
            SELECT id, issue_key AS issueKey, issue_type AS issueType,
                   store_id AS storeId, sku_id AS skuId, order_no AS orderNo,
                   detail, status, first_seen_at AS firstSeenAt, last_seen_at AS lastSeenAt
            FROM stock_reconciliation_issue
            WHERE status='OPEN'
            <if test="storeId != null"> AND store_id=#{storeId} </if>
            ORDER BY id
            </script>
            """)
    List<Map<String, Object>> open(@Param("storeId") Long storeId);
}
