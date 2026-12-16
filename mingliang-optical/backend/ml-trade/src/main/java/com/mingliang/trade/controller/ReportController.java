package com.mingliang.trade.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.common.util.DateUtils;
import com.mingliang.trade.client.StoreClient;
import com.mingliang.trade.mapper.OrderMainMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/trade/report")
@RequiredArgsConstructor
public class ReportController {

    private final OrderMainMapper orderMainMapper;
    private final StoreClient storeClient;

    @GetMapping("/metrics")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    @Transactional(readOnly = true)
    public R<Map<String, Object>> metrics(@RequestParam(required = false) String dateFrom,
                                           @RequestParam(required = false) String dateTo) {
        Long storeId = CurrentUserGuard.resolveStore(null);
        Period selected = period(dateFrom, dateTo);
        LocalDate today = LocalDate.now();
        LocalDate lastMonth = today.minusMonths(1);
        LocalDate lastYear = today.minusYears(1);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("payments", orderMainMapper.paymentMetrics(storeId, selected.from(), selected.to()));
        result.put("productRanking", orderMainMapper.productRanking(storeId, selected.from(), selected.to()));
        result.put("averageLabHours", orderMainMapper.averageLabHours(storeId, selected.from(), selected.to()));
        result.put("today", orderMainMapper.summary(storeId, today, today));
        result.put("monthToDate", orderMainMapper.summary(storeId, today.withDayOfMonth(1), today).get("totalAmount"));
        result.put("previousMonthToDate", orderMainMapper.summary(storeId, lastMonth.withDayOfMonth(1), lastMonth).get("totalAmount"));
        result.put("previousYearToDate", orderMainMapper.summary(storeId, lastYear.withDayOfMonth(1), lastYear).get("totalAmount"));
        return R.ok(result);
    }

    /**
     * 营收报表：总览 + 按日 + 按门店 + 按品类。
     * 口径：已支付且未取消的订单（pay_time 不为空）。
     * 数据范围：店长只看本店，总部与管理员看全部。
     * 消费者无权查看营收（经营数据不向顾客开放）。
     */
    @GetMapping({"/summary", "/dashboard"})
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    @Transactional(readOnly = true)
    public R<Map<String, Object>> summary(@RequestParam(required = false) String dateFrom,
                                          @RequestParam(required = false) String dateTo) {
        Long storeId = CurrentUserGuard.resolveStore(null);
        Period period = period(dateFrom, dateTo);
        LocalDate from = period.from();
        LocalDate to = period.to();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scope", storeId == null ? "全部门店" : storeScopeLabel(storeId));
        result.put("dateFrom", from);
        result.put("dateTo", to);
        result.put("total", orderMainMapper.summary(storeId, from, to));
        result.put("daily", orderMainMapper.dailyRevenue(storeId, from, to));
        result.put("stores", orderMainMapper.storeRevenue(storeId, from, to));
        result.put("categories", orderMainMapper.categoryRevenue(storeId, from, to));
        result.put("orderStatus", orderMainMapper.statusCounts(storeId, from, to));
        return R.ok(result);
    }

    /** 报表范围文案优先用门店名，避免直接显示「门店 1」。 */
    private String storeScopeLabel(Long storeId) {
        try {
            R<Map<String, Object>> response = storeClient.detail(storeId);
            if (response != null && response.getCode() == 0 && response.getData() != null) {
                Object name = response.getData().get("name");
                if (name != null && !String.valueOf(name).isBlank()) {
                    return String.valueOf(name);
                }
            }
        } catch (Exception ignored) {
            // 门店服务不可用时退回编号，不影响报表主体数据
        }
        return "门店 " + storeId;
    }

    /** 总部视角：各门店今日 / 近 7 日对比，只有总部和管理员能调 */
    @GetMapping("/store-compare")
    @RequireRole({HQ_OPS, SYS_ADMIN})
    public R<List<Map<String, Object>>> storeCompare() {
        return R.ok(orderMainMapper.storeCompare());
    }

    private record Period(LocalDate from, LocalDate to) {}

    private Period period(String dateFrom, String dateTo) {
        LocalDate to = dateTo == null || dateTo.isBlank()
                ? LocalDate.now() : DateUtils.parseDate(dateTo, "结束日期");
        LocalDate from = dateFrom == null || dateFrom.isBlank()
                ? to.minusDays(29) : DateUtils.parseDate(dateFrom, "开始日期");
        if (from.isAfter(to)) throw new BizException(400, "开始日期不能晚于结束日期");
        return new Period(from, to);
    }

    @GetMapping("/order-status")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<Map<String, Object>>> statusCounts(@RequestParam(required = false) String dateFrom,
                                                @RequestParam(required = false) String dateTo) {
        Period p = period(dateFrom, dateTo);
        return R.ok(orderMainMapper.statusCounts(CurrentUserGuard.resolveStore(null), p.from(), p.to()));
    }

    @GetMapping("/revenue-trend")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<Map<String, Object>>> dailyRevenue(@RequestParam(required = false) String dateFrom,
                                                @RequestParam(required = false) String dateTo) {
        Period p = period(dateFrom, dateTo);
        return R.ok(orderMainMapper.dailyRevenue(CurrentUserGuard.resolveStore(null), p.from(), p.to()));
    }

    @GetMapping("/category")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<Map<String, Object>>> categoryRevenue(@RequestParam(required = false) String dateFrom,
                                                @RequestParam(required = false) String dateTo) {
        Period p = period(dateFrom, dateTo);
        return R.ok(orderMainMapper.categoryRevenue(CurrentUserGuard.resolveStore(null), p.from(), p.to()));
    }
}
