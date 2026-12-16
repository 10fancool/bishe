package com.mingliang.trade.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.trade.entity.OrderMain;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 报表统计。
 *
 * 口径说明（论文 4.x 可直接引用）：
 * 营收 = 已支付及之后的订单（pay_time IS NOT NULL，且未取消、未退款），
 * 因为「待审核 / 待支付」的钱还没收到，计入会把营收算虚。
 * 日趋势按 pay_time 分组而不是 create_time：营收发生在收款日，不是下单日。
 */
@Mapper
public interface OrderMainMapper extends BaseMapper<OrderMain> {

    @Select("""
            <script>
            SELECT DATE_FORMAT(pay_time, '%Y-%m-%d') AS day,
                   COUNT(*) AS orders,
                   IFNULL(SUM(total_amount), 0) AS amount
            FROM order_main
            WHERE pay_time IS NOT NULL AND status NOT IN ('CANCELLED', 'REFUNDED')
            <if test="storeId != null"> AND store_id = #{storeId} </if>
            <if test="dateFrom != null"> AND pay_time &gt;= #{dateFrom} </if>
            <if test="dateTo != null"> AND pay_time &lt; DATE_ADD(#{dateTo}, INTERVAL 1 DAY) </if>
            GROUP BY DATE_FORMAT(pay_time, '%Y-%m-%d')
            ORDER BY day DESC
            </script>
            """)
    List<Map<String, Object>> dailyRevenue(@Param("storeId") Long storeId,
                                           @Param("dateFrom") LocalDate dateFrom,
                                           @Param("dateTo") LocalDate dateTo);

    @Select("""
            <script>
            SELECT store_id AS storeId,
                   COUNT(*) AS orders,
                   IFNULL(SUM(total_amount), 0) AS amount
            FROM order_main
            WHERE pay_time IS NOT NULL AND status NOT IN ('CANCELLED', 'REFUNDED')
            <if test="storeId != null"> AND store_id = #{storeId} </if>
            <if test="dateFrom != null"> AND pay_time &gt;= #{dateFrom} </if>
            <if test="dateTo != null"> AND pay_time &lt; DATE_ADD(#{dateTo}, INTERVAL 1 DAY) </if>
            GROUP BY store_id
            ORDER BY amount DESC
            </script>
            """)
    List<Map<String, Object>> storeRevenue(@Param("storeId") Long storeId,
                                           @Param("dateFrom") LocalDate dateFrom,
                                           @Param("dateTo") LocalDate dateTo);

    @Select("""
            <script>
            WITH line_amounts AS (
                SELECT o.order_no, i.id, COALESCE(p.category,'OTHER') AS category,
                       COALESCE(i.qty,0) AS qty, COALESCE(i.price*i.qty,0) AS gross, o.total_amount AS net
                FROM order_main o
                LEFT JOIN order_item i ON i.order_no=o.order_no
                LEFT JOIN product_sku s ON s.id=i.sku_id
                LEFT JOIN product_spu p ON p.id=s.spu_id
                WHERE o.pay_time IS NOT NULL AND o.status NOT IN ('CANCELLED','REFUNDED')
                <if test="storeId != null"> AND o.store_id = #{storeId} </if>
                <if test="dateFrom != null"> AND o.pay_time &gt;= #{dateFrom} </if>
                <if test="dateTo != null"> AND o.pay_time &lt; DATE_ADD(#{dateTo}, INTERVAL 1 DAY) </if>
            ), shares AS (
                SELECT line_amounts.*,
                       SUM(gross) OVER (PARTITION BY order_no) AS base_amount,
                       SUM(gross) OVER (PARTITION BY order_no ORDER BY id ROWS UNBOUNDED PRECEDING) AS running_amount,
                       ROW_NUMBER() OVER (PARTITION BY order_no ORDER BY id) AS line_no
                FROM line_amounts
            )
            SELECT category, SUM(qty) AS qty, SUM(gross) AS grossAmount,
                   SUM(CASE WHEN base_amount=0 THEN IF(line_no=1,net,0)
                       ELSE ROUND(net*running_amount/base_amount,2)
                            - ROUND(net*(running_amount-gross)/base_amount,2) END) AS amount
            FROM shares GROUP BY category ORDER BY amount DESC
            </script>
            """)
    List<Map<String, Object>> categoryRevenue(@Param("storeId") Long storeId,
                                              @Param("dateFrom") LocalDate dateFrom,
                                              @Param("dateTo") LocalDate dateTo);

    @Select("""
            <script>
            SELECT COUNT(*) AS totalOrders,
                   IFNULL(SUM(total_amount), 0) AS totalAmount,
                   IFNULL(SUM(points_discount),0) AS pointsDiscount,
                   IFNULL(SUM(coupon_discount),0) AS couponDiscount,
                   IFNULL(AVG(total_amount), 0) AS avgAmount
            FROM order_main
            WHERE pay_time IS NOT NULL AND status NOT IN ('CANCELLED', 'REFUNDED')
            <if test="storeId != null"> AND store_id = #{storeId} </if>
            <if test="dateFrom != null"> AND pay_time &gt;= #{dateFrom} </if>
            <if test="dateTo != null"> AND pay_time &lt; DATE_ADD(#{dateTo}, INTERVAL 1 DAY) </if>
            </script>
            """)
    Map<String, Object> summary(@Param("storeId") Long storeId,
                                @Param("dateFrom") LocalDate dateFrom,
                                @Param("dateTo") LocalDate dateTo);

    /**
     * 总部视角：各门店今日 + 近 7 日对比。
     * 只统计已支付订单，避免把待支付算进营收。
     */
    @Select("""
            SELECT o.store_id AS storeId,
                   SUM(CASE WHEN DATE(o.pay_time) = CURDATE() THEN 1 ELSE 0 END) AS todayOrders,
                   IFNULL(SUM(CASE WHEN DATE(o.pay_time) = CURDATE() THEN o.total_amount ELSE 0 END), 0) AS todayAmount,
                   SUM(CASE WHEN o.pay_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY) THEN 1 ELSE 0 END) AS weekOrders,
                   IFNULL(SUM(CASE WHEN o.pay_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY) THEN o.total_amount ELSE 0 END), 0) AS weekAmount,
                   COUNT(DISTINCT o.member_id) AS customers
            FROM order_main o
            WHERE o.pay_time IS NOT NULL AND o.status NOT IN ('CANCELLED', 'REFUNDED')
            GROUP BY o.store_id
            ORDER BY todayAmount DESC
            """)
    List<Map<String, Object>> storeCompare();

    @Select("SELECT * FROM order_main WHERE order_no=#{no} FOR UPDATE")
    OrderMain lock(String no);

    default OrderMain lockOwned(String no) {
        OrderMain order = lock(no);
        if (order == null) throw new BizException(404, "订单不存在");
        CurrentUserGuard.checkMember(order.getMemberId());
        CurrentUserGuard.checkStore(order.getStoreId());
        if (order.getPendingAction() != null) throw new BizException(409, "订单正在处理，请稍后刷新");
        return order;
    }

    /** 所有写操作在锁定订单后使用同一个状态和版本前置条件。 */
    default void change(OrderMain old, OrderMain patch) {
        int changed = update(patch, Wrappers.<OrderMain>lambdaUpdate()
                .eq(OrderMain::getId, old.getId()).eq(OrderMain::getStatus, old.getStatus())
                .eq(OrderMain::getVersion, old.getVersion())
                .set(OrderMain::getVersion, old.getVersion() + 1)
                .set(old.getPendingAction() != null, OrderMain::getPendingAction, null));
        if (changed != 1) throw new BizException(409, "订单状态已变化，请刷新");
    }

    @Select("""
            SELECT COUNT(*) FROM order_item i
            JOIN product_sku k ON k.id=i.sku_id JOIN product_spu p ON p.id=k.spu_id
            WHERE i.order_no=#{no} AND p.category='LENS'
            """)
    int countLensItems(String no);

    default boolean requiresPrescription(OrderMain order) {
        return "CUSTOM".equals(order.getLensType()) || countLensItems(order.getOrderNo()) > 0;
    }

    @Select("""
            <script>
            SELECT status, COUNT(*) AS orders,
                   SUM(IF(pending_action IS NULL,0,1)) AS processing
            FROM order_main
            WHERE create_time &gt;= #{dateFrom} AND create_time &lt; DATE_ADD(#{dateTo}, INTERVAL 1 DAY)
            <if test="storeId != null"> AND store_id = #{storeId} </if>
            GROUP BY status ORDER BY status
            </script>
            """)
    List<Map<String, Object>> statusCounts(@Param("storeId") Long storeId,
                                           @Param("dateFrom") LocalDate dateFrom,
                                           @Param("dateTo") LocalDate dateTo);
    @Select("""
            <script>
            SELECT COUNT(*) AS paidOrders,
                   COUNT(CASE WHEN status='FINISHED' THEN 1 END) AS finishedOrders,
                   COUNT(CASE WHEN status='REFUNDED' THEN 1 END) AS refundedOrders,
                   COALESCE(SUM(total_amount + COALESCE(points_discount,0) + COALESCE(coupon_discount,0)),0) AS gross,
                   COALESCE(SUM(COALESCE(points_discount,0) + COALESCE(coupon_discount,0)),0) AS discounts,
                   COALESCE(SUM(total_amount),0) AS collected,
                   COALESCE(SUM(CASE WHEN status='REFUNDED' THEN total_amount ELSE 0 END),0) AS refunded
            FROM order_main
            WHERE pay_time &gt;= #{from} AND pay_time &lt; DATE_ADD(#{to}, INTERVAL 1 DAY)
              AND status &lt;&gt; 'CANCELLED'
            <if test="storeId != null"> AND store_id=#{storeId} </if>
            </script>
            """)
    Map<String, Object> paymentMetrics(Long storeId, LocalDate from, LocalDate to);

    @Select("""
            <script>
            SELECT i.sku_id AS skuId, MAX(i.sku_name) AS skuName, SUM(i.qty) AS quantity
            FROM order_item i JOIN order_main o ON o.order_no=i.order_no
            WHERE o.pay_time &gt;= #{from} AND o.pay_time &lt; DATE_ADD(#{to},INTERVAL 1 DAY)
              AND o.status NOT IN ('CANCELLED','REFUNDED')
            <if test="storeId != null"> AND o.store_id=#{storeId} </if>
            GROUP BY i.sku_id ORDER BY quantity DESC,i.sku_id LIMIT 10
            </script>
            """)
    List<Map<String, Object>> productRanking(Long storeId, LocalDate from, LocalDate to);

    @Select("""
            <script>
            SELECT AVG(TIMESTAMPDIFF(MINUTE,l.create_time,n.finish_time)) / 60
            FROM lab_process_node n JOIN lab_order l ON l.lab_no=n.lab_no
            WHERE n.node_code='ARRIVE' AND n.status='DONE'
              AND n.finish_time &gt;= #{from} AND n.finish_time &lt; DATE_ADD(#{to},INTERVAL 1 DAY)
              AND n.finish_time &gt;= l.create_time
            <if test="storeId != null"> AND l.store_id=#{storeId} </if>
            </script>
            """)
    BigDecimal averageLabHours(Long storeId, LocalDate from, LocalDate to);
}
