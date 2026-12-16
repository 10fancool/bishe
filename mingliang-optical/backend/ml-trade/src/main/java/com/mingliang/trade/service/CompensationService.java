package com.mingliang.trade.service;

import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.trade.client.InventoryClient;
import com.mingliang.trade.client.MemberClient;
import com.mingliang.trade.dto.StockBatchRequest;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.service.CompensationQueue.Job;
import com.mingliang.trade.service.CompensationQueue.Type;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/** 请求线程先提交任务再执行。进程退出或响应丢失后，定时任务用同一业务编号继续。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompensationService {
    private final CompensationQueue queue;
    private final TransactionTemplate tx;
    private final InventoryClient inventory;
    private final MemberClient member;
    private final OrderSettlementService settlement;

    // 预先持久化失败清理任务。下单事务删除该记录并持有行锁；回滚、宕机时清理任务重新可见。
    @Transactional(propagation = Propagation.NEVER)
    public OrderMain create(StockBatchRequest stock, Long memberId, Integer points, Supplier<OrderMain> create) {
        String no = stock.bizNo();
        queue.put(no, Type.ABORT_CREATE, memberId, points, stock);
        try {
            return tx.execute(status -> {
                queue.closeGuard(no);
                return create.get();
            });
        } catch (RuntimeException e) {
            try {
                runDue(no);
            } catch (RuntimeException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    @Transactional(propagation = Propagation.NEVER)
    public <T> T commit(String no, Supplier<T> operation) {
        T result = tx.execute(status -> operation.get());
        runDue(no);
        if (queue.busy(no)) throw new BizException(503, "操作已受理，正在核对库存，请稍后刷新订单");
        return result;
    }

    public void reserve(StockBatchRequest stock) {
        require(inventory.reserveBatch(stock));
    }

    public void schedule(OrderMain order, Type type, StockBatchRequest stock) {
        queue.put(order.getOrderNo(), type, order.getMemberId(), order.getPointsUsed(), stock);
        if (type == Type.RELEASE) queue.reverseUsed(order);
    }

    @Scheduled(fixedDelayString = "${ml.order.retry-ms:15000}", initialDelay = 15000)
    public void retry() { runDue(null); }

    private void runDue(String no) {
        // 主任务完成时可能投递积分任务。只多扫一轮，避免失败时立即循环重试。
        for (int round = 0; round < (no == null ? 1 : 2); round++) {
            var ids = queue.due(no);
            if (ids.isEmpty()) break;
            for (long id : ids) {
                try {
                    tx.executeWithoutResult(status -> {
                        Job job = queue.lock(id);
                        if (job == null) return;
                        execute(job);
                        queue.done(id);
                    });
                } catch (RuntimeException e) {
                    log.warn("订单任务待重试 id={}, type={}", id, e.getClass().getSimpleName());
                    queue.failed(id, e instanceof BizException ? e.getMessage() : e.getClass().getSimpleName());
                }
            }
        }
    }

    private void execute(Job job) {
        var p = job.data();
        String no = job.no();
        switch (job.type()) {
            case PAY, REFUND -> settlement.finish(job);
            case ABORT_CREATE -> {
                require(inventory.releaseBatch(p.stock()));
                if (p.points() > 0) require(member.reverse(p.memberId(), no, no + "-REFUND", "下单失败，冲销抵扣"));
            }
            case RELEASE -> require(inventory.releaseBatch(p.stock()));
            case EARN -> require(member.earn(p.memberId(), p.points(), no + "-EARN", "订单消费奖励"));
            case REVERSE_USED -> require(member.reverse(p.memberId(), no, no + "-POINTS-REFUND", "退回抵扣积分"));
            case REVERSE_EARN -> require(member.reverse(p.memberId(), no + "-EARN", no + "-REFUND-EARN", "退款扣回消费积分"));
        }
    }

    static void require(R<?> response) {
        if (response == null) throw new BizException(503, "下游服务无响应");
        if (response.getCode() != 0) throw new BizException(response.getCode(), response.getMsg());
    }
}
