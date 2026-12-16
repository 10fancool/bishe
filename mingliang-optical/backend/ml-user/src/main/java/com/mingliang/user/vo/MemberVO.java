package com.mingliang.user.vo;

import com.mingliang.common.util.MaskUtils;
import com.mingliang.user.entity.Member;

import java.time.LocalDateTime;

/**
 * 会员展示对象。字段名与 Member 保持一致，前端无需改动；
 * 手机号按调用者身份决定是否脱敏。
 */
public record MemberVO(
        Long id,
        String phone,
        String name,
        String level,
        Integer points,
        Long storeId,
        LocalDateTime createTime
) {

    public static MemberVO of(Member member, boolean maskPhone) {
        if (member == null) {
            return null;
        }
        return new MemberVO(
                member.getId(),
                maskPhone ? MaskUtils.maskPhone(member.getPhone()) : member.getPhone(),
                member.getName(),
                member.getLevel(),
                member.getPoints(),
                member.getStoreId(),
                member.getCreateTime());
    }
}
