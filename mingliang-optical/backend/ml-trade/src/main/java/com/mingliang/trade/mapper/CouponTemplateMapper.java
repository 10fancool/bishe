package com.mingliang.trade.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.trade.entity.CouponTemplate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface CouponTemplateMapper extends BaseMapper<CouponTemplate> {

    @Update("""
            UPDATE coupon_template
            SET issued_count = issued_count + 1
            WHERE id = #{id} AND status = 1
              AND valid_from <= NOW() AND valid_to > NOW()
              AND issued_count < total_count
            """)
    int incrementIssued(@Param("id") Long id);

    @Select("SELECT * FROM coupon_template WHERE id=#{id} FOR UPDATE")
    CouponTemplate lock(@Param("id") Long id);

    @Select("""
            SELECT t.* FROM coupon_template t
            LEFT JOIN (SELECT template_id,COUNT(*) AS claimed
                       FROM member_coupon WHERE member_id=#{memberId} GROUP BY template_id) c
              ON c.template_id=t.id
            WHERE t.status=1 AND t.valid_from<=NOW() AND t.valid_to>NOW()
              AND t.issued_count<t.total_count AND COALESCE(c.claimed,0)<t.per_member_limit
            ORDER BY t.threshold_amount,t.id
            """)
    List<CouponTemplate> available(@Param("memberId") Long memberId);
}
