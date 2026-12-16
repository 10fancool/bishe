package com.mingliang.trade.client;

import com.mingliang.common.exception.BizException;
import com.mingliang.common.result.R;
import com.mingliang.common.security.CurrentUserGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 会员归属门店校验（交易侧）。
 *
 * 订单与调修都是“员工代客”写操作，必须先确认会员能不能在本店服务。
 * 用户服务对跨店员工的详情请求会返回业务码 403，这里要把 403 转成
 * 明确的“会员归属其他门店”，不能让前端看到“服务异常”。
 */
@Component
@RequiredArgsConstructor
public class MemberScopeGuard {

    private final MemberClient memberClient;

    /** 员工代客前调用；顾客本人与总部/管理员直接放行。 */
    public void checkServiceable(Long memberId, Long actingStoreId) {
        if (memberId == null || CurrentUserGuard.isConsumer() || CurrentUserGuard.isPrivileged()) {
            return;
        }
        CurrentUserGuard.checkMemberStore(memberStoreId(memberId), actingStoreId);
    }

    /**
     * 读会员归属门店。
     * 读不到（服务不可用、返回异常）一律 fail-closed：宁可不办，也不能放行跨店写入。
     */
    private Long memberStoreId(Long memberId) {
        R<Map<String, Object>> response;
        try {
            response = memberClient.detail(memberId);
        } catch (Exception e) {
            throw new BizException(503, "会员服务暂不可用，请稍后重试");
        }
        if (response == null) {
            throw new BizException(503, "会员服务暂不可用，请稍后重试");
        }
        if (response.getCode() == 403) {
            throw new BizException(403, "该会员归属其他门店，无法在本店办理");
        }
        if (response.getCode() != 0 || response.getData() == null) {
            String message = response.getMsg() == null || response.getMsg().isBlank()
                    ? "会员信息读取失败" : response.getMsg();
            throw new BizException(response.getCode() == 404 ? 404 : 500, message);
        }
        Object storeId = response.getData().get("storeId");
        return storeId instanceof Number number ? number.longValue() : null;
    }
}
