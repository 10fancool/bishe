package com.mingliang.user.controller;

import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import com.mingliang.user.service.UserAdminService;
import com.mingliang.user.vo.StaffUserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 服务间内部接口：只接受网关/Feign 内部令牌调用，不向浏览器暴露。
 */
@RestController
@RequestMapping("/user/internal")
@RequiredArgsConstructor
public class InternalUserController {

    private final UserAdminService userAdminService;

    @GetMapping("/staff/{id}")
    public R<StaffUserVO> staff(@PathVariable Long id) {
        CurrentUserGuard.requireInternal();
        return R.ok(userAdminService.staff(id));
    }
}
