package com.mingliang.inventory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.inventory.entity.Inventory;
import com.mingliang.inventory.entity.StockReservation;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

@Mapper
public interface InventoryMapper extends BaseMapper<Inventory> {

    /**
     * 原子锁定：可用量足够才会更新成功，返回 0 表示库存不足。
     * 这一条 SQL 同时具备并发控制和库存校验能力。
     */
    @Update("""
            UPDATE inventory
            SET locked = locked + #{qty}, version = version + 1
            WHERE sku_id = #{skuId} AND store_id = #{storeId} AND qty - locked >= #{qty}
            """)
    int lock(@Param("skuId") Long skuId, @Param("storeId") Long storeId, @Param("qty") Integer qty);

    @Update("""
            UPDATE inventory
            SET locked = locked - #{qty}, version = version + 1
            WHERE sku_id = #{skuId} AND store_id = #{storeId} AND locked - legacy_locked >= #{qty}
            """)
    int release(@Param("skuId") Long skuId, @Param("storeId") Long storeId, @Param("qty") Integer qty);

    /**
     * 支付确认：把锁定量转为实扣，qty 与 locked 同时减少。
     * 返回 0 说明锁定量不足（数据不一致），必须报错而不是静默。
     */
    @Update("""
            UPDATE inventory
            SET qty = qty - #{qty}, locked = locked - #{qty}, version = version + 1
            WHERE sku_id = #{skuId} AND store_id = #{storeId} AND locked - legacy_locked >= #{qty} AND qty >= #{qty}
            """)
    int confirm(@Param("skuId") Long skuId, @Param("storeId") Long storeId, @Param("qty") Integer qty);

    /**
     * 支付确认回滚：把已实扣的数量恢复为「在库 + 锁定」，
     * 用于支付本地事务失败时恢复下单时的占用量。
     */
    @Update("""
            UPDATE inventory
            SET qty = qty + #{qty}, locked = locked + #{qty}, version = version + 1
            WHERE sku_id = #{skuId} AND store_id = #{storeId}
            """)
    int unconfirm(@Param("skuId") Long skuId, @Param("storeId") Long storeId, @Param("qty") Integer qty);

    /**
     * 入库 / 差错回补：直接增加在库量。
     */
    @Update("""
            UPDATE inventory
            SET qty = qty + #{qty}, version = version + 1
            WHERE sku_id = #{skuId} AND store_id = #{storeId}
            """)
    int inbound(@Param("skuId") Long skuId, @Param("storeId") Long storeId, @Param("qty") Integer qty);

    /**
     * 入库 upsert：门店还没有这个 SKU 的库存行时自动建一行。
     * 用 ON DUPLICATE KEY UPDATE 保证并发出库不会建出重复行。
     */
    @Update("""
            INSERT INTO inventory (sku_id, sku_name, store_id, qty, locked, version)
            VALUES (#{skuId}, #{skuName}, #{storeId}, #{qty}, 0, 0)
            ON DUPLICATE KEY UPDATE qty = qty + #{qty}, version = version + 1
            """)
    int inboundUpsert(@Param("skuId") Long skuId,
                      @Param("skuName") String skuName,
                      @Param("storeId") Long storeId,
                      @Param("qty") Integer qty);

    /**
     * 出库：报废/赠品/内部领用。条件里带 qty - locked >= qty，
     * 保证出库后不会把已锁定的货占掉，也不会把可用量出成负数。
     */
    @Update("""
            UPDATE inventory
            SET qty = qty - #{qty}, version = version + 1
            WHERE sku_id = #{skuId} AND store_id = #{storeId} AND qty - locked >= #{qty}
            """)
    int outbound(@Param("skuId") Long skuId, @Param("storeId") Long storeId, @Param("qty") Integer qty);

    /**
     * 盘点：把在库量直接设置为盘点实数。
     * 条件带 #{qty} >= locked，并发下锁定量增长时也不会盘到低于已售数量。
     */
    @Update("""
            UPDATE inventory
            SET qty = #{qty}, version = version + 1
            WHERE sku_id = #{skuId} AND store_id = #{storeId} AND #{qty} >= locked
            """)
    int stocktake(@Param("skuId") Long skuId, @Param("storeId") Long storeId,
                  @Param("qty") Integer qty);

    /**
     * 商品资料改名后同步库存展示名。库存行不存在时影响 0 行，不视为错误。
     */
    @Update("""
            UPDATE inventory
            SET sku_name = #{skuName}, version = version + 1
            WHERE sku_id = #{skuId}
            """)
    int updateSkuName(@Param("skuId") Long skuId, @Param("skuName") String skuName);

    @Insert("""
            INSERT INTO stock_reservation(reservation_no,order_no,store_id,sku_id,quantity,status,expire_time)
            VALUES(#{key},#{orderNo},#{store},#{sku},#{qty},#{state},DATE_ADD(NOW(), INTERVAL #{minutes} MINUTE))
            ON DUPLICATE KEY UPDATE order_no=order_no
            """)
    void claim(String key, String orderNo, Long store, Long sku, int qty, String state, int minutes);

    @Select("""
            SELECT reservation_no,quantity,status FROM stock_reservation
            WHERE order_no=#{orderNo} AND store_id=#{store} AND sku_id=#{sku} FOR UPDATE
            """)
    StockReservation reservation(String orderNo, Long store, Long sku);

    @Update("""
            UPDATE stock_reservation SET status=#{next},version=version+1
            WHERE reservation_no=#{key} AND status=#{previous}
            """)
    int transition(String key, String previous, String next);

    @Select("SELECT qty-locked FROM inventory WHERE store_id=#{store} AND sku_id=#{sku} FOR UPDATE")
    Integer availableForUpdate(Long store, Long sku);

    @Select("""
            SELECT COUNT(*) FROM inventory i LEFT JOIN (
                SELECT store_id,sku_id,SUM(quantity) reserved FROM stock_reservation
                WHERE status='RESERVED' GROUP BY store_id,sku_id
            ) r ON r.store_id=i.store_id AND r.sku_id=i.sku_id
            WHERE i.locked<>i.legacy_locked+COALESCE(r.reserved,0)
            """)
    int countStockMismatches();

    @Select("SELECT COUNT(*) FROM stock_reservation WHERE status='RESERVED' AND expire_time<=NOW()")
    int countOverdueReservations();

    @Select("""
            SELECT i.store_id AS storeId, i.sku_id AS skuId, i.qty AS qty,
                   i.locked AS locked, i.legacy_locked AS legacyLocked,
                   COALESCE(r.reserved,0) AS reserved
            FROM inventory i
            LEFT JOIN (
                SELECT store_id,sku_id,SUM(quantity) reserved FROM stock_reservation
                WHERE status='RESERVED' GROUP BY store_id,sku_id
            ) r ON r.store_id=i.store_id AND r.sku_id=i.sku_id
            WHERE i.locked<>i.legacy_locked+COALESCE(r.reserved,0)
            ORDER BY i.store_id,i.sku_id
            """)
    List<Map<String, Object>> stockMismatches();

    @Select("""
            SELECT reservation_no AS reservationNo, order_no AS orderNo,
                   store_id AS storeId, sku_id AS skuId, quantity, expire_time AS expireTime
            FROM stock_reservation
            WHERE status='RESERVED' AND expire_time<=NOW()
            ORDER BY expire_time,id
            """)
    List<Map<String, Object>> overdueReservations();

    @Select("""
            <script>
            SELECT store_id AS storeId, COUNT(*) AS skuCount, SUM(qty) AS quantity,
                   SUM(locked) AS locked, SUM(qty-locked) AS available, SUM(legacy_locked) AS legacyLocked,
                   SUM(qty=locked) AS outOfStock, SUM(qty-locked BETWEEN 1 AND warn_threshold) AS lowStock
            FROM inventory
            <if test="storeId != null"> WHERE store_id=#{storeId} </if>
            GROUP BY store_id ORDER BY store_id
            </script>
            """)
    List<Map<String, Object>> overview(@Param("storeId") Long storeId);
}
