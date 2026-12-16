package com.mingliang.trade.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.PageQuery;
import com.mingliang.common.result.PageResult;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.trade.entity.LabOrder;
import com.mingliang.trade.entity.LabProcessNode;
import com.mingliang.trade.entity.OrderEvent;
import com.mingliang.trade.entity.OrderMain;
import com.mingliang.trade.enums.OrderStatus;
import com.mingliang.trade.mapper.LabOrderMapper;
import com.mingliang.trade.mapper.LabProcessNodeMapper;
import com.mingliang.trade.mapper.OrderEventMapper;
import com.mingliang.trade.mapper.OrderMainMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.mingliang.common.security.RoleCode.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 加工工序流转。
 * 六道工序：选片 → 磨边 → 装配 → 质检 → 包装 → 到店。
 *
 * <p>订单状态推进点（与 {@link OrderStatus} 状态机一致）：
 * seq1 选片完成：PENDING_LAB → LAB；
 * seq4 质检完成：LAB → PENDING_QC；
 * seq6 到店完成：PENDING_QC → PENDING_PICKUP。
 * 其余工序只推进加工单本身，不动订单状态。
 */
@Service
@RequiredArgsConstructor
public class LabService {

    public static final String[][] NODES = {
            {"PICK_LENS", "选片"},
            {"EDGE", "磨边"},
            {"ASSEMBLE", "装配"},
            {"QC", "质检"},
            {"PACK", "包装"},
            {"ARRIVE", "到店"}
    };

    private final LabOrderMapper labOrderMapper;
    private final LabProcessNodeMapper nodeMapper;
    private final OrderMainMapper orderMainMapper;
    private final OrderEventMapper eventMapper;
    private final NotifyService notifyService;
    private final AuditReporter auditReporter;

    @Transactional(rollbackFor = Exception.class)
    public LabOrder create(String orderNo, Long storeId, Long memberId, String skuName, String lensType) {
        LabOrder lab = new LabOrder();
        lab.setLabNo(generateNo());
        lab.setOrderNo(orderNo);
        lab.setStoreId(storeId);
        lab.setMemberId(memberId);
        lab.setSkuName(skuName);
        lab.setLensType(lensType == null ? "STOCK" : lensType);
        lab.setCurrentSeq(0);
        lab.setStatus("PROCESSING");
        // 库存片 3 天，定制片 7 天
        int days = "CUSTOM".equals(lab.getLensType()) ? 7 : 3;
        lab.setExpectTime(LocalDateTime.now().plusDays(days));
        labOrderMapper.insert(lab);

        for (int i = 0; i < NODES.length; i++) {
            LabProcessNode node = new LabProcessNode();
            node.setLabNo(lab.getLabNo());
            node.setNodeCode(NODES[i][0]);
            node.setNodeName(NODES[i][1]);
            node.setSeq(i + 1);
            node.setStatus("PENDING");
            nodeMapper.insert(node);
        }
        return lab;
    }

    @Transactional(rollbackFor = Exception.class)
    public LabProcessNode advance(String labNo, String operator) {
        LabOrder lab = lockProcessing(labNo);
        if ("DONE".equals(lab.getStatus())) {
            throw new BizException("该加工单已完成");
        }

        int nextSeq = lab.getCurrentSeq() + 1;
        LabProcessNode node = nodeMapper.selectOne(Wrappers.<LabProcessNode>lambdaQuery()
                .eq(LabProcessNode::getLabNo, labNo)
                .eq(LabProcessNode::getSeq, nextSeq));
        if (node == null) {
            throw new BizException("工序节点不存在");
        }

        // 工序职责分离：
        // - 质检节点只能由质检岗/店长/总部/管理员完成，避免 LAB 直接把质检点掉；
        // - 包装、到店由加工技师或质检岗推进，质检完成后质检岗可继续收尾；
        // - 选片、磨边、装配仍由加工岗完成。
        String nodeCode = node.getNodeCode();
        if ("QC".equals(nodeCode)) {
            CurrentUserGuard.requireAnyRole(QC, STORE_MGR, HQ_OPS, SYS_ADMIN);
        } else if ("PACK".equals(nodeCode) || "ARRIVE".equals(nodeCode)) {
            CurrentUserGuard.requireAnyRole(LAB, QC, STORE_MGR, HQ_OPS, SYS_ADMIN);
        } else {
            CurrentUserGuard.requireAnyRole(LAB, STORE_MGR, HQ_OPS, SYS_ADMIN);
        }

        node.setStatus("DONE");
        node.setOperator(operator);
        node.setFinishTime(LocalDateTime.now());
        nodeMapper.updateById(node);

        lab.setCurrentSeq(nextSeq);
        if (nextSeq >= NODES.length) {
            lab.setStatus("DONE");
        }
        labOrderMapper.updateById(lab);

        // 只有关键工序会推进订单状态，且必须走 OrderStatus 状态机校验。
        OrderStatus from = orderStatusBefore(nextSeq);
        if (from != null) {
            transitOrder(lab.getOrderNo(), from, orderStatusAfter(nextSeq), remarkOf(nextSeq, node));
        }
        auditReporter.report("LAB_ADVANCE",
                "加工单 " + labNo + " 完成工序 " + node.getNodeName());
        return node;
    }

    /**
     * 质检不合格：只允许在当前待检节点为 QC 时操作，记录原因并把加工单退回第一道工序返工。
     * 订单仍停留在 LAB（加工中），返工完成质检后再进入 PENDING_QC。
     */
    @Transactional(rollbackFor = Exception.class)
    public LabProcessNode fail(String labNo, String reason, String operator) {
        LabOrder lab = lockProcessing(labNo);
        if ("DONE".equals(lab.getStatus())) {
            throw new BizException("该加工单已完成");
        }
        if (reason == null || reason.isBlank()) {
            throw new BizException("质检不合格必须填写原因");
        }
        if (reason.trim().length() > 255) throw new BizException(400, "返工原因最多 255 字");
        int nextSeq = lab.getCurrentSeq() + 1;
        LabProcessNode node = nodeMapper.selectOne(Wrappers.<LabProcessNode>lambdaQuery()
                .eq(LabProcessNode::getLabNo, labNo)
                .eq(LabProcessNode::getSeq, nextSeq));
        if (node == null || !"QC".equals(node.getNodeCode())) {
            throw new BizException("只有质检节点可以判定不合格");
        }
        CurrentUserGuard.requireAnyRole(QC, STORE_MGR, HQ_OPS, SYS_ADMIN);

        node.setStatus("FAILED");
        node.setOperator(operator);
        node.setRemark(reason.trim());
        node.setFinishTime(LocalDateTime.now());
        nodeMapper.updateById(node);

        // 退回选片、磨边、装配三道工序；QC 节点保留失败记录，重新完成时覆盖为 DONE。
        List<LabProcessNode> beforeQc = nodeMapper.selectList(Wrappers.<LabProcessNode>lambdaQuery()
                .eq(LabProcessNode::getLabNo, labNo)
                .lt(LabProcessNode::getSeq, nextSeq)
                .orderByAsc(LabProcessNode::getSeq));
        for (LabProcessNode item : beforeQc) {
            item.setStatus("PENDING");
            item.setOperator(null);
            item.setFinishTime(null);
            nodeMapper.update(item, Wrappers.<LabProcessNode>lambdaUpdate()
                    .eq(LabProcessNode::getId, item.getId())
                    .set(LabProcessNode::getOperator, null).set(LabProcessNode::getFinishTime, null));
        }
        lab.setCurrentSeq(0);
        lab.setStatus("PROCESSING");
        labOrderMapper.updateById(lab);

        notifyService.push(lab.getMemberId(), "质检未通过，正在返工",
                "加工单 " + labNo + " 质检未通过：" + reason.trim() + "，门店会尽快返工。",
                "ORDER", lab.getOrderNo() + ":QC_FAIL");
        auditReporter.report("LAB_QC_FAIL",
                "加工单 " + labNo + " 质检不合格，原因：" + reason.trim());
        return node;
    }

    /** 第 nextSeq 道工序完成前，订单应处于的状态；不需要推进订单状态时返回 null。 */
    static OrderStatus orderStatusBefore(int nextSeq) {
        if (nextSeq == 1) {
            return OrderStatus.PENDING_LAB;
        }
        if (nextSeq == 4) {
            return OrderStatus.LAB;
        }
        if (nextSeq >= NODES.length) {
            return OrderStatus.PENDING_QC;
        }
        return null;
    }

    /** 第 nextSeq 道工序完成后，订单应进入的状态。 */
    static OrderStatus orderStatusAfter(int nextSeq) {
        if (nextSeq == 1) {
            return OrderStatus.LAB;
        }
        if (nextSeq == 4) {
            return OrderStatus.PENDING_QC;
        }
        if (nextSeq >= NODES.length) {
            return OrderStatus.PENDING_PICKUP;
        }
        return null;
    }

    private String remarkOf(int nextSeq, LabProcessNode node) {
        if (nextSeq == 1) {
            return "开始加工：" + node.getNodeName();
        }
        if (nextSeq == 4) {
            return "质检完成，进入包装与到店工序";
        }
        return "加工完成，等待取镜";
    }

    private void transitOrder(String orderNo, OrderStatus from, OrderStatus to, String remark) {
        OrderMain order = orderMainMapper.selectOne(
                Wrappers.<OrderMain>lambdaQuery().eq(OrderMain::getOrderNo, orderNo));
        if (order == null) {
            throw new BizException("订单不存在: " + orderNo);
        }
        if (order.getStatus() == null) {
            throw new BizException("订单状态为空: " + orderNo);
        }

        OrderStatus current = OrderStatus.of(order.getStatus());
        if (current == to) {
            // 幂等：订单已被人工提前推进到目标状态时，重复完成工序不再报错。
            return;
        }
        if (current != from || !OrderStatus.canTransit(from, to)) {
            throw new BizException("订单 " + orderNo + " 当前为「" + current.getLabel()
                    + "」，不允许从「" + from.getLabel() + "」流转到「" + to.getLabel() + "」");
        }

        OrderMain update = new OrderMain();
        update.setId(order.getId());
        update.setStatus(to.name());
        if (to == OrderStatus.PENDING_PICKUP) update.setArrivedTime(LocalDateTime.now());
        orderMainMapper.change(order, update);

        OrderEvent event = new OrderEvent();
        event.setOrderNo(orderNo);
        event.setFromStatus(from.name());
        event.setToStatus(to.name());
        event.setOperator("system");
        event.setRemark(remark);
        eventMapper.insert(event);

        if (to == OrderStatus.PENDING_PICKUP) {
            notifyService.push(order.getMemberId(), "眼镜已到店，可以取镜了",
                    "订单 " + orderNo + " 加工完成，请携带取镜码到店取镜。", "PICKUP", orderNo);
        }
    }

    /** 锁顺序固定为加工单再订单，阻止处理中或已退款订单继续加工。 */
    private LabOrder lockProcessing(String labNo) {
        LabOrder lab = labOrderMapper.selectOne(Wrappers.<LabOrder>lambdaQuery()
                .eq(LabOrder::getLabNo, labNo).last("FOR UPDATE"));
        if (lab == null) throw new BizException(404, "加工单不存在");
        CurrentUserGuard.checkStore(lab.getStoreId());
        OrderMain order = orderMainMapper.lock(lab.getOrderNo());
        if (order == null || order.getPendingAction() != null ||
                !List.of("PENDING_LAB", "LAB", "PENDING_QC", "PENDING_PICKUP", "FINISHED").contains(order.getStatus())) {
            throw new BizException(409, "订单状态不允许继续加工");
        }
        return lab;
    }

    public LabOrder getByNo(String labNo) {
        LabOrder lab = labOrderMapper.selectOne(
                Wrappers.<LabOrder>lambdaQuery().eq(LabOrder::getLabNo, labNo));
        if (lab == null) {
            throw new BizException("加工单不存在: " + labNo);
        }
        CurrentUserGuard.checkStore(lab.getStoreId());
        return lab;
    }

    public List<LabProcessNode> nodes(String labNo) {
        return nodeMapper.selectList(Wrappers.<LabProcessNode>lambdaQuery()
                .eq(LabProcessNode::getLabNo, labNo)
                .orderByAsc(LabProcessNode::getSeq));
    }

    public List<LabOrder> list(String status, Long storeId) {
        Long scoped = CurrentUserGuard.resolveStore(storeId);
        return labOrderMapper.selectList(Wrappers.<LabOrder>lambdaQuery()
                .eq(status != null && !status.isBlank(), LabOrder::getStatus, status)
                .eq(scoped != null, LabOrder::getStoreId, scoped)
                .orderByDesc(LabOrder::getId));
    }

    /** 加工单分页：带 page 参数时使用，避免一次性渲染全部工单。 */
    public PageResult<LabOrder> page(String status, Long storeId, Integer page, Integer size) {
        Long scoped = CurrentUserGuard.resolveStore(storeId);
        Page<LabOrder> p = new Page<>(PageQuery.page(page), PageQuery.size(size));
        var query = Wrappers.<LabOrder>lambdaQuery()
                .eq(scoped != null, LabOrder::getStoreId, scoped)
                .orderByDesc(LabOrder::getId);
        if (status != null && !status.isBlank()) {
            switch (status) {
                case "WAITING" -> query.eq(LabOrder::getStatus, "PROCESSING").eq(LabOrder::getCurrentSeq, 0)
                        .notExists("SELECT 1 FROM lab_process_node n WHERE n.lab_no=lab_order.lab_no AND n.node_code='QC' AND n.status='FAILED'");
                case "WORKING" -> query.eq(LabOrder::getStatus, "PROCESSING").between(LabOrder::getCurrentSeq, 1, 2);
                case "QUALITY" -> query.eq(LabOrder::getStatus, "PROCESSING").eq(LabOrder::getCurrentSeq, 3);
                case "PACKING" -> query.eq(LabOrder::getStatus, "PROCESSING").eq(LabOrder::getCurrentSeq, 4);
                case "REWORK" -> query.eq(LabOrder::getStatus, "PROCESSING")
                        .exists("SELECT 1 FROM lab_process_node n WHERE n.lab_no=lab_order.lab_no AND n.node_code='QC' AND n.status='FAILED'");
                default -> query.eq(LabOrder::getStatus, status);
            }
        }
        Page<LabOrder> result = labOrderMapper.selectPage(p, query);
        return PageResult.of(result.getTotal(), result.getRecords());
    }

    public List<LabOrder> byOrderNo(String orderNo) {
        Long scoped = CurrentUserGuard.resolveStore(null);
        return labOrderMapper.selectList(Wrappers.<LabOrder>lambdaQuery()
                .eq(LabOrder::getOrderNo, orderNo)
                .eq(scoped != null, LabOrder::getStoreId, scoped));
    }

    private String generateNo() {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        return "LB" + date + ThreadLocalRandom.current().nextInt(100000, 999999);
    }

    void cancelForRefund(String orderNo) {
        labOrderMapper.update(null, Wrappers.<LabOrder>lambdaUpdate()
                .eq(LabOrder::getOrderNo, orderNo).eq(LabOrder::getStatus, "PROCESSING")
                .set(LabOrder::getStatus, "CANCELLED"));
    }
}
