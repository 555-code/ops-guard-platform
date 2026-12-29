package com.opsguard.system.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.common.api.Result;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.RequireRole;
import com.opsguard.common.security.UserContext;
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
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 系统管理控制器：用户 CRUD、角色与菜单权限分配、数据字典 CRUD、AOP 操作审计日志查询（同学 B 负责）
 */
@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final SysDictMapper dictMapper;
    private final SysOperLogMapper operLogMapper;
    private final PasswordEncoder passwordEncoder;

    public SystemController(
            SysUserMapper userMapper,
            SysRoleMapper roleMapper,
            SysMenuMapper menuMapper,
            SysDictMapper dictMapper,
            SysOperLogMapper operLogMapper,
            PasswordEncoder passwordEncoder
    ) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.menuMapper = menuMapper;
        this.dictMapper = dictMapper;
        this.operLogMapper = operLogMapper;
        this.passwordEncoder = passwordEncoder;
    }

    /** 查询用户列表（附带角色编码与名称，工单分派与用户管理共用） */
    @GetMapping("/users")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    public Result<List<Map<String, Object>>> listUsers(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String roleCode
    ) {
        Map<Long, SysRole> roleMap = roleMapper.selectList(null).stream()
                .collect(Collectors.toMap(SysRole::getId, r -> r, (a, b) -> a));

        List<SysUser> users = userMapper.selectList(
                new LambdaQueryWrapper<SysUser>()
                        .and(keyword != null && !keyword.isBlank(), w -> w
                                .like(SysUser::getUsername, keyword.trim())
                                .or().like(SysUser::getRealName, keyword.trim())
                                .or().like(SysUser::getDeptName, keyword.trim())
                        )
                        .orderByAsc(SysUser::getId)
        );

        List<Map<String, Object>> result = new ArrayList<>();
        for (SysUser u : users) {
            List<Long> roleIds = userMapper.selectRoleIdsByUserId(u.getId());
            List<String> roleCodes = roleIds.stream()
                    .map(roleMap::get)
                    .filter(Objects::nonNull)
                    .map(SysRole::getRoleCode)
                    .toList();
            List<String> roleNames = roleIds.stream()
                    .map(roleMap::get)
                    .filter(Objects::nonNull)
                    .map(SysRole::getRoleName)
                    .toList();

            if (roleCode != null && !roleCode.isBlank() && !roleCodes.contains(roleCode.trim())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", u.getId());
            item.put("username", u.getUsername());
            item.put("realName", u.getRealName());
            item.put("deptName", u.getDeptName());
            item.put("email", u.getEmail());
            item.put("phone", u.getPhone());
            item.put("status", u.getStatus());
            item.put("lastLoginAt", u.getLastLoginAt());
            item.put("createdAt", u.getCreatedAt());
            item.put("roleIds", roleIds);
            item.put("roleCodes", roleCodes);
            item.put("roleNames", roleNames);
            result.add(item);
        }
        return Result.ok(result);
    }

    /** 新增系统用户并绑定角色（BCrypt 加密存储） */
    @PostMapping("/users")
    @RequireRole({"ADMIN"})
    @OperLog(module = "系统管理", action = "新增用户")
    @Transactional(rollbackFor = Exception.class)
    public Result<Map<String, Object>> createUser(@Valid @RequestBody CreateUserRequest req) {
        String username = req.getUsername().trim();
        Long exists = userMapper.selectCount(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username)
        );
        if (exists != null && exists > 0) {
            throw new BizException(400, "登录账号已存在：" + username);
        }
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        user.setRealName(req.getRealName().trim());
        user.setDeptName(req.getDeptName() != null && !req.getDeptName().isBlank() ? req.getDeptName().trim() : "网络运维部");
        user.setEmail(req.getEmail());
        user.setPhone(req.getPhone());
        user.setStatus(req.getStatus() != null ? req.getStatus() : 1);
        userMapper.insert(user);

        List<Long> roleIds = (req.getRoleIds() == null || req.getRoleIds().isEmpty())
                ? List.of(3L)
                : req.getRoleIds().stream().distinct().toList();
        for (Long roleId : roleIds) {
            userMapper.insertUserRole(user.getId(), roleId);
        }
        return Result.ok(Map.of("id", user.getId(), "username", user.getUsername()));
    }

    /** 编辑用户基础信息、启用状态及角色绑定 */
    @PutMapping("/users/{id}")
    @RequireRole({"ADMIN"})
    @OperLog(module = "系统管理", action = "更新用户信息与角色")
    @Transactional(rollbackFor = Exception.class)
    public Result<Void> updateUser(@PathVariable Long id, @Valid @RequestBody UpdateUserRequest req) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        if (id.equals(UserContext.getUserId()) && Integer.valueOf(0).equals(req.getStatus())) {
            throw new BizException(400, "不能停用当前正在登录的管理员账号");
        }
        if (req.getRealName() != null && !req.getRealName().isBlank()) {
            user.setRealName(req.getRealName().trim());
        }
        if (req.getDeptName() != null) {
            user.setDeptName(req.getDeptName().trim());
        }
        if (req.getEmail() != null) {
            user.setEmail(req.getEmail().trim());
        }
        if (req.getPhone() != null) {
            user.setPhone(req.getPhone().trim());
        }
        if (req.getStatus() != null) {
            user.setStatus(req.getStatus());
        }
        userMapper.updateById(user);

        if (req.getRoleIds() != null && !req.getRoleIds().isEmpty()) {
            List<Long> distinctRoles = req.getRoleIds().stream().distinct().toList();
            if (id.equals(UserContext.getUserId()) && !distinctRoles.contains(1L)) {
                throw new BizException(400, "不能移除当前登录管理员的 ADMIN 角色");
            }
            userMapper.deleteUserRoles(id);
            for (Long roleId : distinctRoles) {
                userMapper.insertUserRole(id, roleId);
            }
        }
        return Result.ok();
    }

    /** 管理员重置用户登录密码 */
    @PutMapping("/users/{id}/reset-password")
    @RequireRole({"ADMIN"})
    @OperLog(module = "系统管理", action = "重置用户密码")
    public Result<Void> resetPassword(@PathVariable Long id, @Valid @RequestBody ResetPasswordRequest req) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        user.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        userMapper.updateById(user);
        return Result.ok();
    }

    /** 查询角色列表（含每个角色已授权的 menuIds） */
    @GetMapping("/roles")
    @RequireRole({"ADMIN"})
    public Result<List<Map<String, Object>>> listRoles() {
        List<SysRole> roles = roleMapper.selectList(
                new LambdaQueryWrapper<SysRole>().orderByAsc(SysRole::getId)
        );
        List<Map<String, Object>> list = new ArrayList<>();
        for (SysRole role : roles) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", role.getId());
            item.put("roleCode", role.getRoleCode());
            item.put("roleName", role.getRoleName());
            item.put("description", role.getDescription());
            item.put("status", role.getStatus());
            item.put("menuIds", roleMapper.selectMenuIdsByRoleId(role.getId()));
            list.add(item);
        }
        return Result.ok(list);
    }

    /** 更新角色说明与菜单权限映射 */
    @PutMapping("/roles/{id}/menus")
    @RequireRole({"ADMIN"})
    @OperLog(module = "系统管理", action = "配置角色菜单权限")
    @Transactional(rollbackFor = Exception.class)
    public Result<Void> updateRoleMenus(@PathVariable Long id, @RequestBody UpdateRoleMenusRequest req) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BizException(404, "角色不存在");
        }
        if (req.getDescription() != null) {
            role.setDescription(req.getDescription().trim());
            roleMapper.updateById(role);
        }
        if (req.getMenuIds() != null) {
            if ("ADMIN".equalsIgnoreCase(role.getRoleCode()) && req.getMenuIds().isEmpty()) {
                throw new BizException(400, "系统管理员角色至少保留一项菜单权限");
            }
            roleMapper.deleteRoleMenus(id);
            for (Long menuId : req.getMenuIds().stream().distinct().toList()) {
                roleMapper.insertRoleMenu(id, menuId);
            }
        }
        return Result.ok();
    }

    /** 查询菜单权限树或平铺列表 */
    @GetMapping("/menus")
    @RequireRole({"ADMIN"})
    public Result<List<SysMenu>> listMenus(@RequestParam(defaultValue = "false") boolean tree) {
        List<SysMenu> flat = menuMapper.selectList(
                new LambdaQueryWrapper<SysMenu>().orderByAsc(SysMenu::getParentId, SysMenu::getSortOrder, SysMenu::getId)
        );
        if (!tree) {
            return Result.ok(flat);
        }
        Map<Long, SysMenu> map = new LinkedHashMap<>();
        for (SysMenu m : flat) {
            m.setChildren(new ArrayList<>());
            map.put(m.getId(), m);
        }
        List<SysMenu> roots = new ArrayList<>();
        for (SysMenu m : flat) {
            if (m.getParentId() == null || m.getParentId() == 0L) {
                roots.add(m);
            } else {
                SysMenu parent = map.get(m.getParentId());
                if (parent != null) {
                    parent.getChildren().add(m);
                } else {
                    roots.add(m);
                }
            }
        }
        return Result.ok(roots);
    }

    /** 查询数据字典列表 */
    @GetMapping("/dicts")
    public Result<List<SysDict>> listDicts(
            @RequestParam(required = false) String dictType,
            @RequestParam(defaultValue = "false") boolean includeDisabled
    ) {
        LambdaQueryWrapper<SysDict> wrapper = new LambdaQueryWrapper<SysDict>()
                .eq(!includeDisabled, SysDict::getStatus, 1)
                .eq(dictType != null && !dictType.isBlank(), SysDict::getDictType, dictType)
                .orderByAsc(SysDict::getDictType, SysDict::getSortOrder, SysDict::getId);
        return Result.ok(dictMapper.selectList(wrapper));
    }

    /** 新增数据字典项 */
    @PostMapping("/dicts")
    @RequireRole({"ADMIN"})
    @OperLog(module = "系统管理", action = "新增数据字典")
    public Result<SysDict> createDict(@Valid @RequestBody DictRequest req) {
        Long dup = dictMapper.selectCount(new LambdaQueryWrapper<SysDict>()
                .eq(SysDict::getDictType, req.getDictType().trim())
                .eq(SysDict::getDictValue, req.getDictValue().trim()));
        if (dup != null && dup > 0) {
            throw new BizException(400, "同一字典类型下已存在相同字典值");
        }
        SysDict dict = new SysDict();
        dict.setDictType(req.getDictType().trim());
        dict.setDictLabel(req.getDictLabel().trim());
        dict.setDictValue(req.getDictValue().trim());
        dict.setTagStyle(req.getTagStyle() != null && !req.getTagStyle().isBlank() ? req.getTagStyle() : "info");
        dict.setSortOrder(req.getSortOrder() != null ? req.getSortOrder() : 0);
        dict.setStatus(req.getStatus() != null ? req.getStatus() : 1);
        dictMapper.insert(dict);
        return Result.ok(dict);
    }

    /** 更新数据字典项 */
    @PutMapping("/dicts/{id}")
    @RequireRole({"ADMIN"})
    @OperLog(module = "系统管理", action = "更新数据字典")
    public Result<SysDict> updateDict(@PathVariable Long id, @Valid @RequestBody DictRequest req) {
        SysDict dict = dictMapper.selectById(id);
        if (dict == null) {
            throw new BizException(404, "数据字典不存在");
        }
        dict.setDictType(req.getDictType().trim());
        dict.setDictLabel(req.getDictLabel().trim());
        dict.setDictValue(req.getDictValue().trim());
        if (req.getTagStyle() != null) {
            dict.setTagStyle(req.getTagStyle());
        }
        if (req.getSortOrder() != null) {
            dict.setSortOrder(req.getSortOrder());
        }
        if (req.getStatus() != null) {
            dict.setStatus(req.getStatus());
        }
        dictMapper.updateById(dict);
        return Result.ok(dict);
    }

    /** 删除数据字典项 */
    @DeleteMapping("/dicts/{id}")
    @RequireRole({"ADMIN"})
    @OperLog(module = "系统管理", action = "删除数据字典")
    public Result<Void> deleteDict(@PathVariable Long id) {
        dictMapper.deleteById(id);
        return Result.ok();
    }

    /** 分页条件查询 AOP 操作审计日志 */
    @GetMapping("/logs")
    @RequireRole({"ADMIN"})
    public Result<Page<SysOperLog>> pageLogs(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "15") long size,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String moduleName,
            @RequestParam(required = false) Integer status
    ) {
        Page<SysOperLog> page = operLogMapper.selectPage(
                new Page<>(current, size),
                new LambdaQueryWrapper<SysOperLog>()
                        .like(username != null && !username.isBlank(), SysOperLog::getUsername, username)
                        .like(moduleName != null && !moduleName.isBlank(), SysOperLog::getModuleName, moduleName)
                        .eq(status != null, SysOperLog::getStatus, status)
                        .orderByDesc(SysOperLog::getId)
        );
        return Result.ok(page);
    }

    @Data
    public static class CreateUserRequest {
        @NotBlank(message = "登录账号不能为空")
        @Size(min = 3, max = 40, message = "登录账号长度需在 3-40 个字符之间")
        private String username;
        @NotBlank(message = "初始密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度至少 6 位")
        private String password;
        @NotBlank(message = "真实姓名不能为空")
        private String realName;
        private String deptName;
        private String email;
        private String phone;
        private Integer status;
        private List<Long> roleIds;
    }

    @Data
    public static class UpdateUserRequest {
        private String realName;
        private String deptName;
        private String email;
        private String phone;
        private Integer status;
        private List<Long> roleIds;
    }

    @Data
    public static class ResetPasswordRequest {
        @NotBlank(message = "新密码不能为空")
        @Size(min = 6, max = 64, message = "新密码长度至少 6 位")
        private String newPassword;
    }

    @Data
    public static class UpdateRoleMenusRequest {
        private String description;
        private List<Long> menuIds;
    }

    @Data
    public static class DictRequest {
        @NotBlank(message = "字典类型不能为空")
        private String dictType;
        @NotBlank(message = "展示名称不能为空")
        private String dictLabel;
        @NotBlank(message = "字典值不能为空")
        private String dictValue;
        private String tagStyle;
        private Integer sortOrder;
        private Integer status;
    }
}
