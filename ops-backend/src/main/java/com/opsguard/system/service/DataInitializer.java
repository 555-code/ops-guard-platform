package com.opsguard.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.rag.service.KnowledgeSeedService;
import com.opsguard.system.entity.SysUser;
import com.opsguard.system.mapper.SysUserMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 首次启动初始化器：
 * 1) 将 schema.sql 中的占位密码哈希替换为合法 BCrypt 哈希
 * 2) 当安全知识库为空时自动预置 15 条标准网络安全与运维 SOP 切片
 */
@Slf4j
@Component
public class DataInitializer implements ApplicationRunner {

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final OpsProperties opsProperties;
    private final KnowledgeSeedService knowledgeSeedService;

    public DataInitializer(
            SysUserMapper userMapper,
            PasswordEncoder passwordEncoder,
            OpsProperties opsProperties,
            KnowledgeSeedService knowledgeSeedService
    ) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.opsProperties = opsProperties;
        this.knowledgeSeedService = knowledgeSeedService;
    }

    @Override
    public void run(ApplicationArguments args) {
        initDemoPasswordsIfNeeded();
        try {
            knowledgeSeedService.seedDefaultsIfEmpty();
        } catch (Exception ex) {
            log.warn("安全知识库预置检查跳过: {}", ex.getMessage());
        }
    }

    private void initDemoPasswordsIfNeeded() {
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
