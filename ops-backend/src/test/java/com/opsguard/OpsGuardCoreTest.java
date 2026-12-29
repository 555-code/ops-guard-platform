package com.opsguard;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.common.security.JwtUtil;
import com.opsguard.common.security.LoginUser;
import com.opsguard.system.entity.SysUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OpsGuardCoreTest {

    @Test
    void jwtAndBcryptAndLambdaWrapperWorkOnCurrentJdk() {
        // 1. 测试 BCrypt
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String hash = encoder.encode("OpsGuard@2026");
        assertTrue(encoder.matches("OpsGuard@2026", hash));
        assertFalse(encoder.matches("OpsGuard@2026", "$2a$10$REPLACE_WITH_BCRYPT_HASH_ON_BOOT_ENG01_00000000000000"));

        // 2. 测试 JWT
        OpsProperties props = new OpsProperties();
        props.getSecurity().setJwtSecret("OpsGuard-Local-Dev-Jwt-Secret-Change-In-Production-2026!");
        props.getSecurity().setJwtExpireHours(24);
        JwtUtil jwtUtil = new JwtUtil(props);
        String token = jwtUtil.generateToken(new LoginUser(3L, "eng01", "李工", List.of("OPS_ENGINEER")));
        LoginUser parsed = jwtUtil.parseToken(token);
        assertEquals(3L, parsed.getUserId());
        assertEquals("eng01", parsed.getUsername());
        assertEquals(List.of("OPS_ENGINEER"), parsed.getRoles());

        // 3. 测试 MyBatis-Plus LambdaQueryWrapper 在当前 JDK 下的反射解析
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new Configuration(), ""), SysUser.class);
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, "eng01");
        assertNotNull(wrapper.getTargetSql());
    }
}
