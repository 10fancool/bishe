package com.mingliang.store.client;

import com.mingliang.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Map;

/**
 * 会员档案（门店侧只读）。
 * 只用于代客预约/验光前确认会员归属门店；Feign 拦截器会带上内部令牌与当前用户上下文。
 */
@FeignClient(name = "ml-user", contextId = "storeMemberClient", path = "/user/member")
public interface MemberClient {

    @GetMapping("/{id}")
    R<Map<String, Object>> detail(@PathVariable("id") Long id);
}
