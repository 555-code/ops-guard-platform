package com.opsguard.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_oper_log")
public class SysOperLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String username;
    private String moduleName;
    private String actionDesc;
    private String requestMethod;
    private String requestUri;
    private String requestParams;
    private String clientIp;
    private Integer status;
    private String errorMsg;
    private Integer costMs;
    private LocalDateTime createdAt;
}
