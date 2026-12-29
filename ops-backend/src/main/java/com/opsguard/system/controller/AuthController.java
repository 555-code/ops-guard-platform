package com.opsguard.system.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.opsguard.common.api.Result;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.JwtUtil;
import com.opsguard.common.security.LoginUser;
import com.opsguard.common.security.UserContext;
import com.opsguard.system.entity.SysMenu;
import com.opsguard.system.entity.SysUser;
import com.opsguard.system.mapper.SysUserMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 身份认证与动态菜单控制器（同学 B 负责）
 */
@RestController
@RequestMapping("/api")
public class AuthController {

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public AuthController(SysUserMapper userMapper, PasswordEncoder passwordEncoder, JwtUtil jwtUtil) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
    }

    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        return Result.ok(Map.of(
                "status", "UP",
                "service", "ops-backend",
                "timestamp", LocalDateTime.now().toString()
        ));
    }

    @PostMapping("/auth/login")
    @OperLog(module = "身份认证", action = "用户登录")
    public Result<Map<String, Object>> login(@Valid @RequestBody LoginRequest req) {
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.getUsername().trim())
        );
        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPasswordHash())) {
            throw new BizException(401, "账号或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(403, "账号已被停用，请联系管理员");
        }

        List<String> roles = userMapper.selectRoleCodesByUserId(user.getId());
        List<SysMenu> menus = buildMenuTree(userMapper.selectMenusByUserId(user.getId()));
        LoginUser loginUser = new LoginUser(user.getId(), user.getUsername(), user.getRealName(), roles);
        String token = jwtUtil.generateToken(loginUser);

        user.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(user);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("token", token);
        resp.put("user", Map.of(
                "id", user.getId(),
                "username", user.getUsername(),
                "realName", user.getRealName(),
                "deptName", user.getDeptName() == null ? "" : user.getDeptName(),
                "roles", roles
        ));
        resp.put("menus", menus);
        return Result.ok(resp);
    }

    @GetMapping("/auth/me")
    public Result<Map<String, Object>> currentUser() {
        LoginUser ctx = UserContext.get();
        SysUser user = userMapper.selectById(ctx.getUserId());
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        List<String> roles = userMapper.selectRoleCodesByUserId(user.getId());
        List<SysMenu> menus = buildMenuTree(userMapper.selectMenusByUserId(user.getId()));
        return Result.ok(Map.of(
                "user", Map.of(
                        "id", user.getId(),
                        "username", user.getUsername(),
                        "realName", user.getRealName(),
                        "deptName", user.getDeptName() == null ? "" : user.getDeptName(),
                        "roles", roles
                ),
                "menus", menus
        ));
    }

    @PostMapping("/auth/logout")
    @OperLog(module = "身份认证", action = "退出登录")
    public Result<Void> logout() {
        return Result.ok();
    }

    /** 当前登录用户自助修改密码（校验原密码） */
    @PutMapping("/auth/password")
    @OperLog(module = "身份认证", action = "修改个人密码")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest req) {
        SysUser user = userMapper.selectById(UserContext.getUserId());
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        if (!passwordEncoder.matches(req.getOldPassword(), user.getPasswordHash())) {
            throw new BizException(400, "原密码输入不正确");
        }
        if (req.getNewPassword().length() < 6) {
            throw new BizException(400, "新密码长度不能少于 6 位");
        }
        user.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        userMapper.updateById(user);
        return Result.ok();
    }

    private List<SysMenu> buildMenuTree(List<SysMenu> flatMenus) {
        Map<Long, SysMenu> map = new LinkedHashMap<>();
        for (SysMenu m : flatMenus) {
            m.setChildren(new ArrayList<>());
            map.put(m.getId(), m);
        }
        List<SysMenu> roots = new ArrayList<>();
        for (SysMenu m : flatMenus) {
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
        return roots;
    }

    @Data
    public static class LoginRequest {
        @NotBlank(message = "请输入登录账号")
        private String username;
        @NotBlank(message = "请输入登录密码")
        private String password;
    }

    @Data
    public static class ChangePasswordRequest {
        @NotBlank(message = "请输入原密码")
        private String oldPassword;
        @NotBlank(message = "请输入新密码")
        private String newPassword;
    }
}
