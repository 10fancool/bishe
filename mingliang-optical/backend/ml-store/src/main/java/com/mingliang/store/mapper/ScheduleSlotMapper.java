package com.mingliang.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.store.entity.ScheduleSlot;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ScheduleSlotMapper extends BaseMapper<ScheduleSlot> {

    /**
     * 原子占号：只有 booked < capacity 时才会更新成功。
     * 返回 0 表示号源已满，这是防超约的关键。
     */
    @Update("""
            UPDATE schedule_slot
            SET booked = booked + 1
            WHERE id = #{id} AND status = 1 AND booked < capacity
            """)
    int book(@Param("id") Long id);

    @Update("""
            UPDATE schedule_slot
            SET booked = booked - 1
            WHERE id = #{id} AND booked > 0
            """)
    int release(@Param("id") Long id);
}
