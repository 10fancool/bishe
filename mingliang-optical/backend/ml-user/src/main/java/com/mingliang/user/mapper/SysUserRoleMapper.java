package com.mingliang.user.mapper;

import com.mingliang.user.vo.RoleAssignmentVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SysUserRoleMapper {

    @Select("SELECT id FROM sys_role WHERE code = #{roleCode}")
    Long selectRoleId(@Param("roleCode") String roleCode);

    @Select("""
            SELECT r.code AS roleCode, r.name AS roleName,
                   ur.expire_at AS expireAt, ur.reason, ur.granted_by AS grantedBy
            FROM sys_user_role ur
            JOIN sys_role r ON r.id = ur.role_id
            WHERE ur.user_id = #{userId}
              AND (ur.expire_at IS NULL OR ur.expire_at > NOW())
            ORDER BY ur.expire_at IS NOT NULL, r.id
            """)
    List<RoleAssignmentVO> selectAssignments(@Param("userId") Long userId);

    @Update("""
            UPDATE sys_user_role
            SET expire_at = #{expireAt}, reason = #{reason},
                granted_by = #{grantedBy}, create_time = NOW()
            WHERE user_id = #{userId} AND role_id = #{roleId}
              AND expire_at IS NOT NULL
            """)
    int updateTemporaryGrant(@Param("userId") Long userId,
                             @Param("roleId") Long roleId,
                             @Param("expireAt") LocalDateTime expireAt,
                             @Param("reason") String reason,
                             @Param("grantedBy") String grantedBy);

    @Insert("""
            INSERT INTO sys_user_role
                (user_id, role_id, expire_at, reason, granted_by, create_time)
            VALUES
                (#{userId}, #{roleId}, NULL, #{reason}, #{grantedBy}, NOW())
            """)
    int insertGrant(@Param("userId") Long userId,
                    @Param("roleId") Long roleId,
                    @Param("reason") String reason,
                    @Param("grantedBy") String grantedBy);

    @Insert("""
            INSERT INTO sys_user_role
                (user_id, role_id, expire_at, reason, granted_by, create_time)
            VALUES
                (#{userId}, #{roleId}, #{expireAt}, #{reason}, #{grantedBy}, NOW())
            """)
    int insertTemporaryGrant(@Param("userId") Long userId,
                             @Param("roleId") Long roleId,
                             @Param("expireAt") LocalDateTime expireAt,
                             @Param("reason") String reason,
                             @Param("grantedBy") String grantedBy);

    @Delete("""
            DELETE FROM sys_user_role
            WHERE user_id = #{userId} AND ROLE_ID = (
                SELECT id FROM sys_role WHERE code = #{roleCode}
            ) AND expire_at IS NOT NULL
            """)
    int revokeTemporaryGrant(@Param("userId") Long userId,
                             @Param("roleCode") String roleCode);

    @Select("""
            SELECT COUNT(*)
            FROM sys_user_role ur
            JOIN sys_role r ON r.id = ur.role_id
            WHERE ur.user_id = #{userId} AND r.code = #{roleCode}
            """)
    long countRole(@Param("userId") Long userId, @Param("roleCode") String roleCode);

    @Select("""
            SELECT COUNT(*)
            FROM sys_user_role ur
            JOIN sys_role r ON r.id = ur.role_id
            WHERE ur.user_id = #{userId} AND r.code = #{roleCode}
              AND ur.expire_at IS NULL
            """)
    long countPermanentRole(@Param("userId") Long userId, @Param("roleCode") String roleCode);

    /** 临时岗位转永久：清空到期时间；已有永久岗位时受影响行数为 0。 */
    @Update("""
            UPDATE sys_user_role
            SET expire_at = NULL, reason = #{reason},
                granted_by = #{grantedBy}, create_time = NOW()
            WHERE user_id = #{userId} AND role_id = #{roleId}
            """)
    int promoteToPermanent(@Param("userId") Long userId,
                           @Param("roleId") Long roleId,
                           @Param("reason") String reason,
                           @Param("grantedBy") String grantedBy);

    @Delete("""
            DELETE FROM sys_user_role
            WHERE user_id = #{userId} AND expire_at IS NULL
              AND role_id = (SELECT id FROM sys_role WHERE code = #{roleCode})
            """)
    int revokePermanentRole(@Param("userId") Long userId,
                            @Param("roleCode") String roleCode);
}
