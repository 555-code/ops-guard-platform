package com.opsguard.common.security;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 当前请求解析后的登录用户上下文对象
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginUser {

    private Long userId;
    private String username;
    private String realName;
    private List<String> roles;

    public boolean hasRole(String roleCode) {
        return roles != null && roleCode != null && roles.contains(roleCode);
    }
}
