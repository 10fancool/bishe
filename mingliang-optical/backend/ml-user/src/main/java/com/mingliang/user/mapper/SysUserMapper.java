package com.mingliang.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.user.entity.SysMenu;
import com.mingliang.user.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    @Select("""
            SELECT r.code
            FROM sys_role r
            JOIN sys_user_role ur ON r.id = ur.role_id
            WHERE ur.user_id = #{userId}
              AND (ur.expire_at IS NULL OR ur.expire_at > NOW())
            """)
    List<String> selectRoleCodes(@Param("userId") Long userId);

    @Select("""
            SELECT DISTINCT m.*
            FROM sys_menu m
            JOIN sys_role_menu rm ON m.id = rm.menu_id
            JOIN sys_user_role ur ON ur.role_id = rm.role_id
            WHERE ur.user_id = #{userId}
              AND (ur.expire_at IS NULL OR ur.expire_at > NOW())
              AND m.status = 1
            ORDER BY m.sort ASC
            """)
    List<SysMenu> selectMenus(@Param("userId") Long userId);

    @Select("""
            SELECT CONCAT(permission, '|', resource_type, '|', resource_id,
                          '|', COALESCE(store_id, ''))
            FROM sys_resource_grant
            WHERE user_id = #{userId}
              AND status = 1
              AND valid_from <= NOW()
              AND expire_at > NOW()
            ORDER BY id
            """)
    List<String> selectActiveResourceGrants(@Param("userId") Long userId);

    @Update("""
            UPDATE sys_user
            SET status = #{status}, session_version = session_version + 1, update_time = NOW()
            WHERE id = #{userId}
            """)
    int updateStatusAndRevokeSessions(@Param("userId") Long userId,
                                      @Param("status") Integer status);

    @Update("""
            UPDATE sys_user
            SET session_version = session_version + 1, update_time = NOW()
            WHERE id = #{userId}
            """)
    int revokeSessions(@Param("userId") Long userId);

    /** 调整门店归属并递增会话版本，调店后旧 JWT 立即失效。 */
    @Update("""
            UPDATE sys_user
            SET store_id = #{storeId}, session_version = session_version + 1, update_time = NOW()
            WHERE id = #{userId}
            """)
    int updateStoreAndRevokeSessions(@Param("userId") Long userId,
                                     @Param("storeId") Long storeId);

    /** 改密/重置密码并递增会话版本，强制旧 token 失效。 */
    @Update("""
            UPDATE sys_user
            SET password = #{password}, session_version = session_version + 1, update_time = NOW()
            WHERE id = #{userId}
            """)
    int updatePasswordAndRevokeSessions(@Param("userId") Long userId,
                                        @Param("password") String password);
}
