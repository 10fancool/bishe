package com.mingliang.trade.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.mingliang.common.result.R;
import com.mingliang.common.security.RequireRole;
import com.mingliang.trade.dto.RepairCreateDTO;
import com.mingliang.trade.entity.RepairOrder;
import com.mingliang.trade.service.RepairService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/trade/repair")
@RequiredArgsConstructor
public class RepairController {

    private final RepairService repairService;

    @GetMapping("/list")
    @RequireRole({CONSUMER, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<?> list(@RequestParam(required = false) String status,
                     @RequestParam(required = false) Long storeId,
                     @RequestParam(required = false) Long memberId,
                     @RequestParam(required = false) Integer page,
                     @RequestParam(required = false) Integer size) {
        if (page != null) {
            return R.ok(repairService.page(status, storeId, memberId, page, size));
        }
        return R.ok(repairService.list(status, storeId, memberId));
    }

    @PostMapping
    @RequireRole({CONSUMER, SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<RepairOrder> create(@Valid @RequestBody RepairCreateDTO dto) {
        return R.ok(repairService.create(dto));
    }

    @PostMapping("/{id}/handle")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<RepairOrder> handle(@PathVariable Long id,
                                 @RequestParam String status,
                                 @RequestParam(required = false) String handler,
                                 @RequestParam(required = false) String reply) {
        return R.ok(repairService.handle(id, status, handler, reply));
    }
}
