package com.mingliang.store.controller;

import static com.mingliang.common.security.RoleCode.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.common.security.RequireRole;
import com.mingliang.common.util.DateUtils;
import com.mingliang.common.util.MaskUtils;
import com.mingliang.store.dto.StoreDTO;
import com.mingliang.store.entity.Optometrist;
import com.mingliang.store.entity.ScheduleSlot;
import com.mingliang.store.entity.Store;
import com.mingliang.store.mapper.OptometristMapper;
import com.mingliang.store.mapper.ScheduleSlotMapper;
import com.mingliang.store.mapper.StoreMapper;
import com.mingliang.store.service.AuditReporter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/store")
@RequiredArgsConstructor
public class StoreController {

    private final StoreMapper storeMapper;
    private final OptometristMapper optometristMapper;
    private final ScheduleSlotMapper slotMapper;
    private final AuditReporter auditReporter;

    @GetMapping("/list")
    public R<List<Store>> list() {
        var query = Wrappers.<Store>lambdaQuery();
        if (CurrentUserGuard.isConsumer()) {
            query.eq(Store::getStatus, 1);
        } else {
            Long scoped = CurrentUserGuard.resolveStore(null);
            query.eq(scoped != null, Store::getId, scoped);
        }
        return R.ok(storeMapper.selectList(query.orderByAsc(Store::getId)));
    }

    @GetMapping("/{id}")
    public R<Store> detail(@PathVariable Long id) {
        Store store = storeMapper.selectById(id);
        if (store == null) {
            throw new BizException("门店不存在");
        }
        CurrentUserGuard.checkStore(id);
        if (CurrentUserGuard.isConsumer() && store.getStatus() != null && store.getStatus() == 0) {
            throw new BizException("该门店当前暂停营业");
        }
        return R.ok(store);
    }

    /** 新增门店：总部运营/系统管理员。 */
    @PostMapping
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Store> create(@Valid @RequestBody StoreDTO dto) {
        Store store = new Store();
        apply(store, dto);
        store.setStatus(dto.status() == null ? 1 : dto.status());
        storeMapper.insert(store);
        auditReporter.report("STORE_CREATE",
                "新增门店 #" + store.getId() + " " + store.getName());
        return R.ok(store);
    }

    /** 编辑门店基础信息：总部运营/系统管理员。 */
    @PutMapping("/{id}")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Store> update(@PathVariable Long id, @Valid @RequestBody StoreDTO dto) {
        Store store = storeMapper.selectById(id);
        if (store == null) {
            throw new BizException("门店不存在");
        }
        apply(store, dto);
        if (dto.status() != null) {
            store.setStatus(dto.status());
        }
        storeMapper.updateById(store);
        auditReporter.report("STORE_UPDATE",
                "编辑门店 #" + id + " " + store.getName());
        return R.ok(store);
    }

    /** 停用门店（软删除）：保留历史订单与排班关联。 */
    @DeleteMapping("/{id}")
    @RequireRole({SYS_ADMIN, HQ_OPS})
    public R<Void> disable(@PathVariable Long id) {
        Store store = storeMapper.selectById(id);
        if (store == null) {
            throw new BizException("门店不存在");
        }
        store.setStatus(0);
        storeMapper.updateById(store);
        auditReporter.report("STORE_DISABLE", "停用门店 #" + id + " " + store.getName());
        return R.ok();
    }

    private void apply(Store store, StoreDTO dto) {
        store.setName(dto.name().trim());
        store.setCity(dto.city() == null ? null : dto.city().trim());
        store.setAddress(dto.address() == null ? null : dto.address().trim());
        store.setPhone(dto.phone() == null ? null : dto.phone().trim());
        store.setBusinessHours(dto.businessHours() == null ? null : dto.businessHours().trim());
        store.setLongitude(dto.longitude());
        store.setLatitude(dto.latitude());
    }

    @GetMapping("/{id}/optometrists")
    public R<List<Optometrist>> optometrists(@PathVariable Long id) {
        CurrentUserGuard.checkStore(id);
        List<Optometrist> list = optometristMapper.selectList(
                Wrappers.<Optometrist>lambdaQuery()
                        .eq(Optometrist::getStoreId, id)
                        .eq(Optometrist::getStatus, 1));
        // 店内在职验光师名单对员工可见，但手机号与证件号属于个人隐私，必须脱敏。
        list.forEach(o -> {
            o.setPhone(MaskUtils.maskPhone(o.getPhone()));
            o.setCertNo(MaskUtils.maskCertNo(o.getCertNo()));
        });
        return R.ok(list);
    }

    /**
     * 员工查号源明细（含 capacity/booked）。顾客端走 /store/public/slots 的三态接口，
     * 此接口只对门店岗位开放，避免消费者拿到排班饱和度的具体数字。
     */
    @GetMapping("/slots")
    @RequireRole({SALES, STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<List<ScheduleSlot>> slots(@RequestParam Long optometristId,
                                       @RequestParam String date) {
        Optometrist optometrist = optometristMapper.selectById(optometristId);
        if (optometrist == null) {
            throw new BizException("验光师不存在");
        }
        // 号源明细会暴露排班饱和度，门店岗位只能查本店验光师的号源
        CurrentUserGuard.checkStore(optometrist.getStoreId());
        LocalDate workDate = DateUtils.parseDate(date, "日期");
        return R.ok(slotMapper.selectList(
                Wrappers.<ScheduleSlot>lambdaQuery()
                        .eq(ScheduleSlot::getOptometristId, optometristId)
                        .eq(ScheduleSlot::getWorkDate, workDate)
                        .eq(ScheduleSlot::getStatus, 1)
                        .orderByAsc(ScheduleSlot::getStartTime)));
    }

    /** 店长只能切换自己门店；总部和管理员可切换全部门店。 */
    @PostMapping("/{id}/status")
    @RequireRole({STORE_MGR, HQ_OPS, SYS_ADMIN})
    public R<Store> updateStatus(@PathVariable Long id, @RequestParam Integer value) {
        CurrentUserGuard.checkStore(id);
        Store store = storeMapper.selectById(id);
        if (store == null) {
            throw new BizException("门店不存在");
        }
        if (value == null || (value != 0 && value != 1)) {
            throw new BizException("门店状态只能是营业或打烊");
        }
        store.setStatus(value);
        storeMapper.updateById(store);
        auditReporter.report("STORE_STATUS",
                "门店 #" + id + " " + store.getName() + " 状态改为 "
                        + (value == 1 ? "营业" : "打烊"));
        return R.ok(store);
    }

    @PostMapping("/display-names")
    public R<Map<Long, String>> displayNames(@RequestBody List<Long> ids) {
        CurrentUserGuard.checkDisplayBatch(ids);
        Long scope = CurrentUserGuard.resolveStore(null);
        return R.ok(storeMapper.selectList(Wrappers.<Store>lambdaQuery()
                .select(Store::getId, Store::getName).in(Store::getId, ids)
                .eq(scope != null, Store::getId, scope)
                .eq(CurrentUserGuard.isConsumer(), Store::getStatus, 1))
                .stream().collect(java.util.stream.Collectors.toMap(Store::getId, Store::getName)));
    }
}
