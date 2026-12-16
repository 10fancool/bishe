package com.mingliang.trade.dto;

import java.util.List;

/**
 * 其他服务推送员工通知：按门店 + 角色写入。
 */
public record StaffNotifyPushDTO(
        Long storeId,
        List<String> roleCodes,
        String title,
        String content,
        String type,
        String bizNo
) {
}
