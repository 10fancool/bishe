package com.mingliang.inventory.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.exception.BizException;
import com.mingliang.inventory.dto.OutboundDTO;
import com.mingliang.inventory.dto.StocktakeDTO;
import com.mingliang.inventory.dto.TransferDTO;
import com.mingliang.inventory.entity.Inventory;
import com.mingliang.inventory.entity.StockLog;
import com.mingliang.inventory.mapper.InventoryMapper;
import com.mingliang.inventory.mapper.StockLogMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static com.mingliang.common.security.RoleCode.STORE_MGR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StockOperationTest {

    @Mock
    private InventoryMapper inventoryMapper;

    @Mock
    private StockLogMapper stockLogMapper;

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    private StockService service() {
        return new StockService(inventoryMapper, stockLogMapper);
    }

    private void loginStoreManager(Long storeId) {
        UserContext.set(new LoginUser(2L, "manager01", storeId, null,
                List.of(STORE_MGR), List.of(), false));
    }

    private Inventory inventory(int qty, int locked) {
        Inventory inv = new Inventory();
        inv.setSkuId(6L);
        inv.setStoreId(1L);
        inv.setSkuName("明月 1.56 常规");
        inv.setQty(qty);
        inv.setLocked(locked);
        return inv;
    }

    // ---------------------------------------------------------------- 出库

    /** 出库超过可用量：条件更新影响 0 行，必须报业务错误且不写流水 */
    @Test
    void outboundRejectsWhenAvailableNotEnough() {
        loginStoreManager(1L);
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(inventory(10, 8));
        when(inventoryMapper.outbound(6L, 1L, 5)).thenReturn(0);

        BizException error = assertThrows(BizException.class, () -> service().outbound(
                new OutboundDTO(6L, 1L, 5, "报废", null)));

        assertEquals(409, error.getCode());
        assertEquals("出库失败：可用库存不足（当前可用 2）", error.getMessage());
        verify(stockLogMapper, never()).insert(any(StockLog.class));
    }

    /** 出库成功：流水记录类型、原因、操作人、前后可用量 */
    @Test
    void outboundWritesLogWithReason() {
        loginStoreManager(1L);
        // getBySku 会读两次（存在性检查 + 取可用量），出库后再读一次
        when(inventoryMapper.selectOne(any(Wrapper.class)))
                .thenReturn(inventory(10, 2), inventory(10, 2), inventory(7, 2));
        when(inventoryMapper.outbound(6L, 1L, 3)).thenReturn(1);

        service().outbound(new OutboundDTO(6L, 1L, 3, "演示镜架损耗", null));

        ArgumentCaptor<StockLog> captor = ArgumentCaptor.forClass(StockLog.class);
        verify(stockLogMapper).insert(captor.capture());
        StockLog log = captor.getValue();
        assertEquals("OUTBOUND", log.getBizType());
        assertEquals("演示镜架损耗", log.getRemark());
        assertEquals(3, log.getChangeQty());
        assertEquals(8, log.getBeforeQty());
        assertEquals(5, log.getAfterQty());
        assertEquals(2L, log.getOperatorUserId());
        assertEquals("manager01", log.getOperatorName());
        assertEquals(true, log.getBizNo() != null && log.getBizNo().startsWith("OUT"));
    }

    /** 店长不能给其他门店出库 */
    @Test
    void outboundRejectsOtherStore() {
        loginStoreManager(1L);
        BizException error = assertThrows(BizException.class, () -> service().outbound(
                new OutboundDTO(6L, 2L, 1, "报废", null)));
        assertEquals(403, error.getCode());
        verify(inventoryMapper, never()).outbound(anyLong(), anyLong(), anyInt());
    }

    // ---------------------------------------------------------------- 调拨

    /** 调出与调入不能是同一家门店 */
    @Test
    void transferRejectsSameStore() {
        BizException error = assertThrows(BizException.class, () -> service().transfer(
                new TransferDTO(6L, 1L, 1L, 2, "补货", null)));
        assertEquals(500, error.getCode());
        assertEquals("调入门店不能与调出门店相同", error.getMessage());
    }

    /** 调拨成功：两边各一条流水，共用同一个调拨单号 */
    @Test
    void transferWritesBothLogsWithSameNo() {
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(inventory(20, 3));
        when(inventoryMapper.outbound(6L, 1L, 5)).thenReturn(1);

        service().transfer(new TransferDTO(6L, 1L, 2L, 5, "门店补货", "TR-1"));

        verify(inventoryMapper).inboundUpsert(eq(6L), eq("明月 1.56 常规"), eq(2L), eq(5));
        ArgumentCaptor<StockLog> captor = ArgumentCaptor.forClass(StockLog.class);
        verify(stockLogMapper, times(2)).insert(captor.capture());
        List<StockLog> logs = captor.getAllValues();
        assertEquals("TRANSFER_OUT", logs.get(0).getBizType());
        assertEquals(1L, logs.get(0).getStoreId());
        assertEquals("TRANSFER_IN", logs.get(1).getBizType());
        assertEquals(2L, logs.get(1).getStoreId());
        assertEquals("TR-1", logs.get(0).getBizNo());
        assertEquals("TR-1", logs.get(1).getBizNo());
        assertEquals("门店补货", logs.get(1).getRemark());
    }

    /** 调出门店没有该 SKU 库存行：404，不能凭空调入 */
    @Test
    void transferRejectsMissingSourceRow() {
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(null);

        BizException error = assertThrows(BizException.class, () -> service().transfer(
                new TransferDTO(6L, 1L, 2L, 5, "补货", null)));
        assertEquals(404, error.getCode());
        verify(inventoryMapper, never()).inboundUpsert(anyLong(), any(), anyLong(), anyInt());
    }

    /** 调出可用量不足：整体失败，不能只调出一半 */
    @Test
    void transferRejectsWhenSourceNotEnough() {
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(inventory(4, 3));
        when(inventoryMapper.outbound(6L, 1L, 2)).thenReturn(0);

        BizException error = assertThrows(BizException.class, () -> service().transfer(
                new TransferDTO(6L, 1L, 2L, 2, "补货", null)));
        assertEquals(409, error.getCode());
        verify(inventoryMapper, never()).inboundUpsert(anyLong(), any(), anyLong(), anyInt());
        verify(stockLogMapper, never()).insert(any(StockLog.class));
    }

    // ---------------------------------------------------------------- 盘点

    /** 盘点数低于锁定量：已售出的货不能被盘回来 */
    @Test
    void stocktakeRejectsBelowLocked() {
        loginStoreManager(1L);
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(inventory(10, 6));

        BizException error = assertThrows(BizException.class, () -> service().stocktake(
                new StocktakeDTO(6L, 1L, 5, "月末盘点", null)));

        assertEquals(400, error.getCode());
        assertEquals("盘点数量不能低于当前锁定量 6", error.getMessage());
        verify(inventoryMapper, never()).stocktake(anyLong(), anyLong(), anyInt());
    }

    /** 盘点成功：流水带调整前后可用量与原因，调整量可以为负 */
    @Test
    void stocktakeWritesSignedAdjustment() {
        loginStoreManager(1L);
        when(inventoryMapper.selectOne(any(Wrapper.class)))
                .thenReturn(inventory(10, 2), inventory(10, 2), inventory(8, 2));
        when(inventoryMapper.stocktake(6L, 1L, 8)).thenReturn(1);

        service().stocktake(new StocktakeDTO(6L, 1L, 8, "月末盘亏 2 件", null));

        ArgumentCaptor<StockLog> captor = ArgumentCaptor.forClass(StockLog.class);
        verify(stockLogMapper).insert(captor.capture());
        StockLog log = captor.getValue();
        assertEquals("STOCKTAKE", log.getBizType());
        assertEquals(-2, log.getChangeQty());
        assertEquals(8, log.getBeforeQty());
        assertEquals(6, log.getAfterQty());
        assertEquals("月末盘亏 2 件", log.getRemark());
    }

    /** 盘点时库存行不存在：404，提示先入库 */
    @Test
    void stocktakeRejectsMissingRow() {
        loginStoreManager(1L);
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(null);

        BizException error = assertThrows(BizException.class, () -> service().stocktake(
                new StocktakeDTO(6L, 1L, 5, "月末盘点", null)));
        assertEquals(404, error.getCode());
    }
}
