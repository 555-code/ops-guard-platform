package com.opsguard.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.system.entity.SysUser;
import com.opsguard.system.mapper.SysUserMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 首次启动初始化器：将 schema.sql 中的占位密码哈希替换为合法 BCrypt 哈希
 */
@Slf4j
@Component
public class DataInitializer implements ApplicationRunner {

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final OpsProperties opsProperties;

    public DataInitializer(SysUserMapper userMapper, PasswordEncoder passwordEncoder, OpsProperties opsProperties) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.opsProperties = opsProperties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!opsProperties.getSecurity().isInitDemoPasswords()) {
            return;
        }
        String rawDemoPwd = opsProperties.getSecurity().getDemoPassword();
        if (rawDemoPwd == null || rawDemoPwd.isBlank()) {
            return;
        }
        try {
            List<SysUser> placeholders = userMapper.selectList(
                    new LambdaQueryWrapper<SysUser>().likeRight(SysUser::getPasswordHash, "$2a$10$REPLACE_WITH_BCRYPT")
            );
            if (placeholders.isEmpty()) {
                return;
            }
            String encoded = passwordEncoder.encode(rawDemoPwd);
            for (SysUser user : placeholders) {
                user.setPasswordHash(encoded);
                userMapper.updateById(user);
            }
            log.info("已为 {} 个演示账号初始化 BCrypt 密码（账号: admin / lead01 / eng01）", placeholders.size());
        } catch (Exception ex) {
            log.warn("演示账号密码初始化跳过（请确认已导入 sql/schema.sql）: {}", ex.getMessage());
        }
    }
}
