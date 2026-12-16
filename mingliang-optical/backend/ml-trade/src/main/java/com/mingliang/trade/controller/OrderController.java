package com.mingliang.trade.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.PageResult;
import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.common.util.CsvUtils;
import com.mingliang.trade.dto.CreateOrderDTO;
import com.mingliang.trade.dto.RefundRequestDTO;
import com.mingliang.trade.entity.OrderAudit;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.entity.OrderRefund;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.service.OrderCreateService;
import com.mingliang.trade.service.OrderQueryService;
import com.mingliang.trade.service.OrderService;
import com.mingliang.trade.service.RefundService;
import com.mingliang.trade.vo.OrderDetailVO;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/trade/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderQueryService queries;
    private final OrderCreateService creation;
    private final OrderService orderService;
    private final RefundService refundService;

    @PostMapping
    public R<OrderMain> create(@Valid @RequestBody CreateOrderDTO dto) {
        return R.ok(creation.create(dto));
    }

    @GetMapping
    public R<List<OrderMain>> list(@RequestParam(required = false) String status,
                                   @RequestParam(required = false) Long storeId,
                                   @RequestParam(required = false) Long memberId) {
        return R.ok(queries.list(status, storeId, memberId));
    }

    /** 分页查询，后台列表用 */
    @GetMapping("/page")
    public R<PageResult<OrderMain>> page(@RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "10") int size,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(required = false) Long storeId,
                                         @RequestParam(required = false) Long memberId,
                                         @RequestParam(required = false) String keyword) {
        return R.ok(queries.page(status, storeId, memberId, keyword, page, size));
    }

    /** 导出当前筛选条件下的订单（最多 5000 行，数据范围与列表一致）。 */
    @GetMapping("/export")
    @RequireRole({CONSUMER, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public void export(@RequestParam(required = false) String status,
                       @RequestParam(required = false) Long storeId,
                       @RequestParam(required = false) Long memberId,
                       @RequestParam(required = false) String keyword,
                       HttpServletResponse response) {
        List<OrderMain> rows = queries.exportRows(status, storeId, memberId, keyword);
        List<List<String>> data = new ArrayList<>();
        for (OrderMain order : rows) {
            data.add(List.of(
                    nvl(order.getOrderNo()),
                    nvl(order.getStoreId()),
                    nvl(order.getMemberId()),
                    nvl(order.getStatus()),
                    order.getTotalAmount() == null ? "" : order.getTotalAmount().toPlainString(),
                    nvl(order.getOperatorName()),
                    timeText(order.getCreateTime()),
                    timeText(order.getPayTime()),
                    nvl(order.getPickupStatus())
            ));
        }
        String filename = "orders-" + LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
        CsvUtils.write(response, filename,
                List.of("订单号", "门店ID", "会员ID", "状态", "金额",
                        "经办人", "下单时间", "支付时间", "取镜状态"),
                data);
    }

    private String nvl(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String timeText(LocalDateTime value) {
        return value == null ? "" : value.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    @PostMapping("/{orderNo}/prescription/{prescriptionId}")
    @RequireRole({CONSUMER, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<OrderMain> bindPrescription(@PathVariable String orderNo, @PathVariable Long prescriptionId) {
        return R.ok(orderService.bindPrescription(orderNo, prescriptionId));
    }

    @GetMapping("/{orderNo}")
    public R<OrderDetailVO> detail(@PathVariable String orderNo) {
        return R.ok(queries.detail(orderNo));
    }

    /** 订单审核：独立审核岗通过/驳回，驳回时 remark 必填 */
    @PostMapping("/{orderNo}/audit")
    public R<Void> audit(@PathVariable String orderNo,
                         @RequestParam boolean pass,
                         @RequestParam(required = false) String remark) {
        orderService.audit(orderNo, pass, remark);
        return R.ok();
    }

    /** 订单审核记录，前台/后台在详情里展示审批留痕 */
    @GetMapping("/{orderNo}/audits")
    public R<List<OrderAudit>> audits(@PathVariable String orderNo) {
        return R.ok(queries.audits(orderNo));
    }

    /** 顾客/门店发起退款或退货申请：已支付未取镜可退款，已完成可退货。 */
    @PostMapping("/{orderNo}/refund-request")
    @RequireRole({CONSUMER, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<OrderRefund> requestRefund(@PathVariable String orderNo,
                                        @Valid @RequestBody RefundRequestDTO dto) {
        return R.ok(refundService.request(orderNo, dto));
    }

    /** 订单的退款/退货申请记录（含历史驳回），详情页展示。 */
    @GetMapping("/{orderNo}/refunds")
    public R<List<OrderRefund>> refunds(@PathVariable String orderNo) {
        return R.ok(refundService.byOrder(orderNo));
    }

    /** 退款/退货待审核列表：店长看本店，总部/管理员可看全部。 */
    @GetMapping("/refunds/page")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<PageResult<OrderRefund>> refundPage(@RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "10") int size,
                                                 @RequestParam(required = false) String status) {
        return R.ok(refundService.page(status, page, size));
    }

    /** 审核退款/退货：pass=true 通过并回补库存，false 驳回并恢复原状态。 */
    @PostMapping("/{orderNo}/refund/review")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<OrderRefund> reviewRefund(@PathVariable String orderNo,
                                       @RequestParam boolean pass,
                                       @RequestParam(required = false) String remark) {
        return R.ok(refundService.review(orderNo, pass, remark));
    }

    /**
     * 模拟支付：顾客本人支付自己的订单，或店员/店长为顾客代付。
     * 加工、质检、验光、审核岗位不参与收银，一律不可调用。
     */
    @PostMapping("/{orderNo}/pay")
    @RequireRole({CONSUMER, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Void> pay(@PathVariable String orderNo) {
        orderService.pay(orderNo);
        return R.ok();
    }

    /** 取镜核销：店员输入取镜码 */
    @PostMapping("/{orderNo}/pickup")
    public R<Void> pickup(@PathVariable String orderNo, @RequestParam String code) {
        orderService.verifyPickup(orderNo, code);
        return R.ok();
    }

    /** 后台推进状态，例如 target=LAB 表示进入加工中 */
    @PostMapping("/{orderNo}/advance")
    public R<Void> advance(@PathVariable String orderNo, @RequestParam String target) {
        orderService.advance(orderNo, target);
        return R.ok();
    }

    /** 当前状态允许流转的下一批状态，供前端渲染按钮 */
    @GetMapping("/{orderNo}/next")
    public R<List<String>> next(@PathVariable String orderNo) {
        OrderMain order = queries.requireOrder(orderNo);
        if (order.getPendingAction() != null) return R.ok(List.of());
        return R.ok(OrderStatus.nextOf(OrderStatus.of(order.getStatus()))
                .stream().map(Enum::name).toList());
    }
}
