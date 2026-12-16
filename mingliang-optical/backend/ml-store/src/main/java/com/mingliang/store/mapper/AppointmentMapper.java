package com.mingliang.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.store.entity.Appointment;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AppointmentMapper extends BaseMapper<Appointment> {
}
