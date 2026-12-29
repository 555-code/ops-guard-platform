package com.opsguard.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.opsguard.system.entity.SysMenu;
import com.opsguard.system.entity.SysUser;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface SysUserMapper extends BaseMapper<SysUser> {

    @Select("""
            SELECT r.role_code
            FROM sys_role r
            INNER JOIN sys_user_role ur ON r.id = ur.role_id
            WHERE ur.user_id = #{userId} AND r.status = 1
            """)
    List<String> selectRoleCodesByUserId(@Param("userId") Long userId);

    @Select("""
            SELECT DISTINCT m.*
            FROM sys_menu m
            INNER JOIN sys_role_menu rm ON m.id = rm.menu_id
            INNER JOIN sys_user_role ur ON rm.role_id = ur.role_id
            WHERE ur.user_id = #{userId} AND m.visible = 1
            ORDER BY m.parent_id ASC, m.sort_order ASC, m.id ASC
            """)
    List<SysMenu> selectMenusByUserId(@Param("userId") Long userId);
}
