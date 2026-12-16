package com.mingliang.trade.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.trade.entity.MemberCoupon;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MemberCouponMapper extends BaseMapper<MemberCoupon> {

    @Update("""
            UPDATE member_coupon
            SET status = 'USED', used_time = NOW(), order_no = #{orderNo}
            WHERE id = #{id} AND member_id = #{memberId} AND status = 'UNUSED'
              AND expire_at > NOW()
            """)
    int use(@Param("id") Long id, @Param("memberId") Long memberId,
            @Param("orderNo") String orderNo);

    @Update("""
            UPDATE member_coupon
            SET status = IF(expire_at>NOW(),'UNUSED','EXPIRED'), used_time = NULL, order_no = NULL
            WHERE id = #{id} AND member_id = #{memberId}
              AND order_no = #{orderNo} AND status = 'USED'
            """)
    int restore(@Param("id") Long id, @Param("memberId") Long memberId,
                @Param("orderNo") String orderNo);
}
