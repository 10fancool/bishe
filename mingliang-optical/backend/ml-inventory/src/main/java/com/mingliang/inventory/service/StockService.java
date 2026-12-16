package com.mingliang.inventory.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.inventory.dto.OutboundDTO;
import com.mingliang.inventory.dto.SkuNameSyncDTO;
import com.mingliang.inventory.dto.StockBatchDTO;
import com.mingliang.inventory.dto.StockDTO;
import com.mingliang.inventory.dto.StocktakeDTO;
import com.mingliang.inventory.dto.TransferDTO;
import com.mingliang.inventory.entity.Inventory;
import com.mingliang.inventory.entity.StockLog;
import com.mingliang.inventory.entity.StockReservation;
import com.mingliang.inventory.mapper.InventoryMapper;
import com.mingliang.inventory.mapper.StockLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.TreeMap;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class StockService {

    private final InventoryMapper inventoryMapper;
    private final StockLogMapper stockLogMapper;

    @Value("${ml.inventory.lock-timeout-minutes:120}")
    private int checkMinutes = 120;

    private enum Action {
        LOCK(null, "RESERVED"), RELEASE("RESERVED", "RELEASED"),
        CONFIRM("RESERVED", "CONFIRMED"), UNCONFIRM("CONFIRMED", "RESERVED"),
        RETURN("CONFIRMED", "RETURNED");

        final String from;
        final String to;
        Action(String from, String to) {
            this.from = from;
            this.to = to;
        }
    }

    private record Key(Long store, Long sku) {}

    // 同批相同 SKU 合并、固定加锁顺序。任一明细失败，整批库存和流水一起回滚。
    private void batch(StockBatchDTO batch, Action action) {
        var quantities = new TreeMap<Key, Integer>(Comparator.comparing(Key::store).thenComparing(Key::sku));
        try {
            for (var item : batch.items()) {
                quantities.merge(new Key(item.storeId(), item.skuId()), item.qty(), Math::addExact);
            }
        } catch (ArithmeticException overflow) {
            throw new BizException(400, "商品数量合计超出范围");
        }
        quantities.forEach((k, qty) -> move(new StockDTO(k.sku(), k.store(), qty, batch.bizNo()), action));
    }

    private void move(StockDTO dto, Action action) {
        Long sku = dto.skuId(), store = dto.storeId();
        int qty = dto.qty();
        String no = dto.bizNo();
        if (no == null || no.isBlank() || no.length() > 64 || qty <= 0) {
            throw new BizException(400, "库存预占需要有效的订单编号和正数数量");
        }
        String key = UUID.randomUUID().toString();
        StockReservation row = inventoryMapper.reservation(no, store, sku);
        boolean firstLock = false;
        if (action == Action.LOCK && row == null) {
            // 只有下单/审核预占可以首次写入台账；释放必须先有真实预占。
            inventoryMapper.claim(key, no, store, sku, qty, action.to, checkMinutes);
            row = inventoryMapper.reservation(no, store, sku);
            firstLock = row != null && key.equals(row.reservationNo());
        }
        if (action != Action.LOCK && row == null) {
            throw new BizException(409, "订单预占不存在，请核对库存台账");
        }
        if (row == null || row.quantity() != qty) {
            throw new BizException(409, "订单预占不存在或数量不符，请核对库存");
        }
        if (!firstLock) {
            if (action.to.equals(row.status())) return;
            if (!row.status().equals(action.from)
                    || inventoryMapper.transition(row.reservationNo(), action.from, action.to) != 1) {
                throw new BizException(409, "订单预占状态冲突，请核对库存");
            }
        }
        Integer before = inventoryMapper.availableForUpdate(store, sku);
        if (before == null) throw new BizException(409, "门店无该商品的库存记录");
        int changed = switch (action) {
            case LOCK -> inventoryMapper.lock(sku, store, qty);
            case RELEASE -> inventoryMapper.release(sku, store, qty);
            case CONFIRM -> inventoryMapper.confirm(sku, store, qty);
            case UNCONFIRM -> inventoryMapper.unconfirm(sku, store, qty);
            case RETURN -> inventoryMapper.inbound(sku, store, qty);
        };
        if (changed != 1) throw new BizException(409, "库存不足或预占数量不一致");
        writeLog(sku, store, action.name(), no, qty, before, inventoryMapper.availableForUpdate(store, sku));
    }

    @Transactional
    public void lock(StockDTO dto) { move(dto, Action.LOCK); }

    @Transactional
    public void release(StockDTO dto) { move(dto, Action.RELEASE); }

    @Transactional
    public void confirm(StockDTO dto) { move(dto, Action.CONFIRM); }

    @Transactional
    public void unconfirm(StockDTO dto) { move(dto, Action.UNCONFIRM); }

    @Transactional
    public void reserveBatch(StockBatchDTO dto) { batch(dto, Action.LOCK); }

    @Transactional
    public void confirmBatch(StockBatchDTO dto) { batch(dto, Action.CONFIRM); }

    @Transactional
    public void releaseBatch(StockBatchDTO dto) { batch(dto, Action.RELEASE); }

    @Transactional
    public void returnBatch(StockBatchDTO dto) { batch(dto, Action.RETURN); }

    /** 入库：门店没有该 SKU 库存行时自动建行。店长只能给本店入库，总部/管理员不限。 */
    @Transactional(rollbackFor = Exception.class)
    public void inbound(StockDTO dto) {
        // 内部补偿调用（Feign 带内部令牌）不携带门店角色，不受本店校验限制；
        // 店长通过界面入库时角色命中 STORE_SCOPED，只能操作本门店，防止跨店写库存。
        CurrentUserGuard.checkStore(dto.storeId());
        String no = bizNo(dto.bizNo(), "IN");
        if (!register(no, "INBOUND", dto.skuId(), dto.storeId(), null, dto.qty(), dto.skuName())) return;
        int before = available(dto.skuId(), dto.storeId());
        String skuName = dto.skuName() == null || dto.skuName().isBlank()
                ? "SKU-" + dto.skuId() : dto.skuName();
        inventoryMapper.inboundUpsert(dto.skuId(), skuName, dto.storeId(), dto.qty());
        writeLog(dto.skuId(), dto.storeId(), "INBOUND", no, dto.qty(),
                before, available(dto.skuId(), dto.storeId()));
    }

    /**
     * 出库：报废、赠品、内部领用等非订单出库。
     * 条件更新里带 qty - locked >= qty，可用量不足直接失败，不会出现负库存。
     */
    @Transactional(rollbackFor = Exception.class)
    public void outbound(OutboundDTO dto) {
        CurrentUserGuard.checkStore(dto.storeId());
        String no = bizNo(dto.bizNo(), "OUT");
        if (!register(no, "OUTBOUND", dto.skuId(), dto.storeId(), null, dto.qty(), dto.reason())) return;
        Inventory inventory = lockRow(dto.skuId(), dto.storeId());
        if (inventory == null) {
            throw new BizException(404, "该门店没有此 SKU 的库存记录，请先入库");
        }
        int before = available(dto.skuId(), dto.storeId());
        if (inventoryMapper.outbound(dto.skuId(), dto.storeId(), dto.qty()) == 0) {
            throw new BizException(409, "出库失败：可用库存不足（当前可用 " + before + "）");
        }
        writeLog(dto.skuId(), dto.storeId(), "OUTBOUND", no,
                dto.qty(), before, available(dto.skuId(), dto.storeId()), dto.reason().trim());
    }

    /**
     * 门店间调拨：调出扣减 + 调入增加（门店无行则建行），两边各写一条流水。
     * 全部在同一个事务里，任意一边失败整体回滚，不会出现「调出了但没调入」。
     */
    @Transactional(rollbackFor = Exception.class)
    public void transfer(TransferDTO dto) {
        if (dto.fromStoreId().equals(dto.toStoreId())) {
            throw new BizException("调入门店不能与调出门店相同");
        }
        String no = bizNo(dto.bizNo(), "TR");
        if (!register(no, "TRANSFER", dto.skuId(), dto.fromStoreId(), dto.toStoreId(), dto.qty(), dto.reason())) return;
        // Always lock stores in the same order, including transfers in opposite directions.
        boolean sourceFirst = dto.fromStoreId() < dto.toStoreId();
        Inventory first = lockRow(dto.skuId(), Math.min(dto.fromStoreId(), dto.toStoreId()));
        Inventory second = lockRow(dto.skuId(), Math.max(dto.fromStoreId(), dto.toStoreId()));
        Inventory source = sourceFirst ? first : second;
        if (source == null) {
            throw new BizException(404, "调出门店没有此 SKU 的库存记录");
        }
        int fromBefore = source.getQty() - source.getLocked();
        Inventory destination = sourceFirst ? second : first;
        int toBefore = destination == null ? 0 : destination.getQty() - destination.getLocked();
        if (inventoryMapper.outbound(dto.skuId(), dto.fromStoreId(), dto.qty()) == 0) {
            throw new BizException(409, "调拨失败：调出门店可用库存不足（当前可用 " + fromBefore + "）");
        }
        String skuName = source.getSkuName() == null || source.getSkuName().isBlank()
                ? "SKU-" + dto.skuId() : source.getSkuName();
        inventoryMapper.inboundUpsert(dto.skuId(), skuName, dto.toStoreId(), dto.qty());

        String reason = dto.reason().trim();
        writeLog(dto.skuId(), dto.fromStoreId(), "TRANSFER_OUT", no, dto.qty(),
                fromBefore, available(dto.skuId(), dto.fromStoreId()), reason);
        writeLog(dto.skuId(), dto.toStoreId(), "TRANSFER_IN", no, dto.qty(),
                toBefore, available(dto.skuId(), dto.toStoreId()), reason);
    }

    /**
     * 盘点：把在库量直接改成盘点实数，并写一条带原因和操作人的流水。
     * 实数低于锁定量说明盘点把已售出的货盘回来了，必须拒绝。
     */
    @Transactional(rollbackFor = Exception.class)
    public void stocktake(StocktakeDTO dto) {
        CurrentUserGuard.checkStore(dto.storeId());
        String no = bizNo(dto.bizNo(), "ST");
        if (!register(no, "STOCKTAKE", dto.skuId(), dto.storeId(), null, dto.actualQty(), dto.reason())) return;
        Inventory inventory = lockRow(dto.skuId(), dto.storeId());
        if (inventory == null) {
            throw new BizException(404, "该门店没有此 SKU 的库存记录，请先入库");
        }
        int locked = inventory.getLocked() == null ? 0 : inventory.getLocked();
        if (dto.actualQty() < locked) {
            throw new BizException(400, "盘点数量不能低于当前锁定量 " + locked);
        }
        int before = available(dto.skuId(), dto.storeId());
        // 条件更新同时挡住并发：盘点期间锁定量增长时整条 SQL 影响 0 行
        if (inventoryMapper.stocktake(dto.skuId(), dto.storeId(), dto.actualQty()) == 0) {
            throw new BizException(409, "盘点失败：锁定数量已变化，请刷新后重试");
        }
        int after = available(dto.skuId(), dto.storeId());
        writeLog(dto.skuId(), dto.storeId(), "STOCKTAKE", no,
                after - before, before, after, dto.reason().trim());
    }

    /** 商品资料改名后同步库存展示名，不写库存流水（数量未变化）。 */    @Transactional(rollbackFor = Exception.class)
    public void updateSkuName(SkuNameSyncDTO dto) {
        inventoryMapper.updateSkuName(dto.skuId(), dto.skuName().trim());
    }

    public Inventory getBySku(Long skuId, Long storeId) {
        return inventoryMapper.selectOne(Wrappers.<Inventory>lambdaQuery()
                .eq(Inventory::getSkuId, skuId)
                .eq(Inventory::getStoreId, storeId));
    }

    private Inventory lockRow(Long skuId, Long storeId) {
        return inventoryMapper.selectOne(Wrappers.<Inventory>lambdaQuery()
                .eq(Inventory::getSkuId, skuId)
                .eq(Inventory::getStoreId, storeId).last("FOR UPDATE"));
    }

    private int available(Long skuId, Long storeId) {
        Inventory inv = lockRow(skuId, storeId);
        return inv == null ? 0 : inv.getQty() - inv.getLocked();
    }

    private void writeLog(Long skuId, Long storeId, String bizType, String bizNo,
                          Integer changeQty, int beforeQty, int afterQty) {
        writeLog(skuId, storeId, bizType, bizNo, changeQty, beforeQty, afterQty, null);
    }

    /** remark 只给出库/调拨/盘点等人工操作写入，系统占用的流水留空 */
    private void writeLog(Long skuId, Long storeId, String bizType, String bizNo,
                          Integer changeQty, int beforeQty, int afterQty, String remark) {
        StockLog log = new StockLog();
        log.setSkuId(skuId);
        log.setStoreId(storeId);
        log.setBizType(bizType);
        log.setBizNo(bizNo);
        log.setChangeQty(changeQty);
        log.setBeforeQty(beforeQty);
        log.setAfterQty(afterQty);
        log.setOperatorUserId(UserContext.userId());
        log.setOperatorName(UserContext.username());
        log.setRemark(remark);
        stockLogMapper.insert(log);
    }

    /** 人工操作统一生成业务号，调用方不传时也能在流水页按单号追一条操作 */
    private String bizNo(String provided, String prefix) {
        if (provided != null && !provided.isBlank()) {
            return provided.trim();
        }
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }

    /** 与库存、流水使用同一事务。并发提交等待首笔提交或回滚后再核对。 */
    private boolean register(String no, String type, Long sku, Long store, Long target, int qty, String note) {
        if (no.length() > 64) throw new BizException(400, "业务号最多 64 字符");
        String payload = type + "|" + UserContext.userId() + "|" + sku + "|" + store + "|" + target
                + "|" + qty + "|" + (note == null ? "" : note.trim());
        try {
            stockLogMapper.register(no, payload);
            return true;
        } catch (DuplicateKeyException duplicate) {
            if (Boolean.TRUE.equals(stockLogMapper.matches(no, payload))) return false;
            throw new BizException(409, "业务号已使用，请核对原操作、经办人和流水");
        }
    }
}
