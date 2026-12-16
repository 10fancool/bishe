package com.mingliang.store.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;

@FeignClient(name = "ml-trade", path = "/trade/notify")
public interface NotifyClient {

    @PostMapping("/internal/push")
    R<Void> push(@RequestBody InternalNotifyDTO dto);

    @PostMapping("/internal/staff-push")
    R<Void> staffPush(@RequestBody StaffNotifyDTO dto);

    record InternalNotifyDTO(
            Long memberId,
            String title,
            String content,
            String type,
            String bizNo
    ) {
    }

    record StaffNotifyDTO(
            Long storeId,
            List<String> roleCodes,
            String title,
            String content,
            String type,
            String bizNo
    ) {
    }
}
