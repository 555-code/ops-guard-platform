package com.opsguard.system.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.common.api.Result;
import com.opsguard.common.security.RequireRole;
import com.opsguard.system.entity.SysDict;
import com.opsguard.system.entity.SysMenu;
import com.opsguard.system.entity.SysOperLog;
import com.opsguard.system.entity.SysRole;
import com.opsguard.system.entity.SysUser;
import com.opsguard.system.mapper.SysDictMapper;
import com.opsguard.system.mapper.SysMenuMapper;
import com.opsguard.system.mapper.SysOperLogMapper;
import com.opsguard.system.mapper.SysRoleMapper;
import com.opsguard.system.mapper.SysUserMapper;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 系统管理控制器：用户/角色/菜单/数据字典/AOP操作日志（同学 B 负责扩展）
 */
@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final SysDictMapper dictMapper;
    private final SysOperLogMapper operLogMapper;

    public SystemController(
            SysUserMapper userMapper,
            SysRoleMapper roleMapper,
            SysMenuMapper menuMapper,
            SysDictMapper dictMapper,
            SysOperLogMapper operLogMapper
    ) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.menuMapper = menuMapper;
        this.dictMapper = dictMapper;
        this.operLogMapper = operLogMapper;
    }

    @GetMapping("/users")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    public Result<List<SysUser>> listUsers() {
        return Result.ok(userMapper.selectList(
                new LambdaQueryWrapper<SysUser>().orderByAsc(SysUser::getId)
        ));
    }

    @GetMapping("/roles")
    @RequireRole({"ADMIN"})
    public Result<List<SysRole>> listRoles() {
        return Result.ok(roleMapper.selectList(null));
    }

    @GetMapping("/menus")
    @RequireRole({"ADMIN"})
    public Result<List<SysMenu>> listMenus() {
        return Result.ok(menuMapper.selectList(
                new LambdaQueryWrapper<SysMenu>().orderByAsc(SysMenu::getParentId, SysMenu::getSortOrder)
        ));
    }

    @GetMapping("/dicts")
    public Result<List<SysDict>> listDicts(@RequestParam(required = false) String dictType) {
        LambdaQueryWrapper<SysDict> wrapper = new LambdaQueryWrapper<SysDict>()
                .eq(SysDict::getStatus, 1)
                .eq(dictType != null && !dictType.isBlank(), SysDict::getDictType, dictType)
                .orderByAsc(SysDict::getDictType, SysDict::getSortOrder);
        return Result.ok(dictMapper.selectList(wrapper));
    }

    @GetMapping("/logs")
    @RequireRole({"ADMIN"})
    public Result<Page<SysOperLog>> pageLogs(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "15") long size
    ) {
        Page<SysOperLog> page = operLogMapper.selectPage(
                new Page<>(current, size),
                new LambdaQueryWrapper<SysOperLog>().orderByDesc(SysOperLog::getId)
        );
        return Result.ok(page);
    }
}
