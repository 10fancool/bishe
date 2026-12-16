package com.mingliang.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.user.entity.AuditLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLog> {
}
