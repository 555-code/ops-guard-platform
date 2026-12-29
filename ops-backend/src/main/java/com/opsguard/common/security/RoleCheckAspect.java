package com.opsguard.common.security;

import com.opsguard.common.exception.BizException;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * RBAC 角色权限校验切面：校验当前登录用户是否持有 @RequireRole 指定的任一角色
 */
@Aspect
@Component
public class RoleCheckAspect {

    @Before("@annotation(requireRole)")
    public void checkRole(RequireRole requireRole) {
        LoginUser user = UserContext.get();
        if (user == null) {
            throw new BizException(401, "未登录，请先进行身份认证");
        }
        List<String> userRoles = user.getRoles();
        boolean allowed = userRoles != null && Arrays.stream(requireRole.value()).anyMatch(userRoles::contains);
        if (!allowed) {
            throw new BizException(403, "权限不足：当前角色无权执行此操作");
        }
    }
}
