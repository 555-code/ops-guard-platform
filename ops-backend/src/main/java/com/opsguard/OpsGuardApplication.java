package com.opsguard;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * OpsGuard 运维智能体查重与风险检索平台主启动类
 */
@SpringBootApplication
@EnableAsync
@MapperScan("com.opsguard.**.mapper")
public class OpsGuardApplication {

    public static void main(String[] args) {
        SpringApplication.run(OpsGuardApplication.class, args);
    }
}
