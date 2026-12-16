package com.mingliang.store.client;

import com.mingliang.common.result.R;
import com.mingliang.store.dto.StaffUserView;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "ml-user", contextId = "storeUserClient", path = "/user/internal")
public interface UserClient {

    @GetMapping("/staff/{id}")
    R<StaffUserView> staff(@PathVariable("id") Long id);
}
