package com.mingliang.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.user.entity.Member;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MemberMapper extends BaseMapper<Member> {

    /**
     * 原子加减积分：在数据库里执行 points = points + change，
     * 扣减后为负时不更新（返回 0），避免「先查余额再回写」在并发下互相覆盖。
     */
    @Update("UPDATE member SET points = COALESCE(points, 0) + #{change} "
            + "WHERE id = #{memberId} AND COALESCE(points, 0) + #{change} >= 0")
    int addPoints(@Param("memberId") Long memberId, @Param("change") int change);

    @org.apache.ibatis.annotations.Select("SELECT * FROM member WHERE id=#{id} FOR UPDATE")
    Member lock(Long id);
}
