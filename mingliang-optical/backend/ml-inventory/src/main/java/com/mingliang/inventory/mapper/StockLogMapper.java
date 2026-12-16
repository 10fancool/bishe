package com.mingliang.inventory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.inventory.entity.StockLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface StockLogMapper extends BaseMapper<StockLog> {
    @Insert("INSERT INTO manual_stock_request(biz_no, request_hash) VALUES (#{no}, SHA2(#{payload}, 256))")
    void register(@Param("no") String no, @Param("payload") String payload);

    @Select("SELECT request_hash = SHA2(#{payload}, 256) FROM manual_stock_request WHERE biz_no=#{no} FOR SHARE")
    Boolean matches(@Param("no") String no, @Param("payload") String payload);
}
