package com.mingliang.trade.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.trade.entity.LabOrder;
import com.mingliang.trade.entity.LabProcessNode;
import com.mingliang.trade.service.LabService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/trade/lab")
@RequiredArgsConstructor
public class LabController {

    private final LabService labService;

    @GetMapping("/list")
    @RequireRole({LAB, QC, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> list(@RequestParam(required = false) String status,
                     @RequestParam(required = false) Long storeId,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(labService.page(status, storeId, page, size));
        }
        return R.ok(labService.list(status, storeId));
    }

    @GetMapping("/{labNo}")
    @RequireRole({LAB, QC, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Map<String, Object>> detail(@PathVariable String labNo) {
        LabOrder lab = labService.getByNo(labNo);
        return R.ok(Map.of("lab", lab, "nodes", labService.nodes(labNo)));
    }

    @GetMapping("/{labNo}/nodes")
    @RequireRole({LAB, QC, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<LabProcessNode>> nodes(@PathVariable String labNo) {
        labService.getByNo(labNo);
        return R.ok(labService.nodes(labNo));
    }

    /** 推进到下一道工序（质检员需要能推进质检工序） */
    @PostMapping("/{labNo}/advance")
    @RequireRole({LAB, QC, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<LabProcessNode> advance(@PathVariable String labNo) {
        LoginUser user = UserContext.get();
        String operator = user == null ? "system" : user.getUsername();
        return R.ok(labService.advance(labNo, operator));
    }

    /** 质检不合格：记录原因并退回返工。 */
    @PostMapping("/{labNo}/fail")
    @RequireRole({QC, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<LabProcessNode> fail(@PathVariable String labNo,
                                  @RequestParam String reason) {
        LoginUser user = UserContext.get();
        String operator = user == null ? "system" : user.getUsername();
        return R.ok(labService.fail(labNo, reason, operator));
    }

    @GetMapping("/by-order/{orderNo}")
    @RequireRole({LAB, QC, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<LabOrder>> byOrder(@PathVariable String orderNo) {
        return R.ok(labService.byOrderNo(orderNo));
    }
}
