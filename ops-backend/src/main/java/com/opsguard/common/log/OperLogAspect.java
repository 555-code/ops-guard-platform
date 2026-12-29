package com.opsguard.common.log;

import com.opsguard.common.security.LoginUser;
import com.opsguard.common.security.UserContext;
import com.opsguard.system.entity.SysOperLog;
import com.opsguard.system.mapper.SysOperLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;

/**
 * 操作审计日志切面：异步/容错写入 sys_oper_log，不记录敏感口令或二进制文件体
 */
@Slf4j
@Aspect
@Component
public class OperLogAspect {

    private final SysOperLogMapper operLogMapper;

    public OperLogAspect(SysOperLogMapper operLogMapper) {
        this.operLogMapper = operLogMapper;
    }

    @Around("@annotation(operLog)")
    public Object around(ProceedingJoinPoint joinPoint, OperLog operLog) throws Throwable {
        long start = System.currentTimeMillis();
        SysOperLog record = new SysOperLog();
        record.setModuleName(operLog.module());
        record.setActionDesc(operLog.action());
        record.setCreatedAt(LocalDateTime.now());

        LoginUser user = UserContext.get();
        if (user != null) {
            record.setUserId(user.getUserId());
            record.setUsername(user.getUsername());
        }

        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            HttpServletRequest req = attrs.getRequest();
            record.setRequestMethod(req.getMethod());
            record.setRequestUri(req.getRequestURI());
            record.setClientIp(req.getRemoteAddr());
        }

        try {
            Object result = joinPoint.proceed();
            record.setStatus(1);
            return result;
        } catch (Throwable ex) {
            record.setStatus(0);
            String msg = ex.getMessage();
            record.setErrorMsg(msg != null && msg.length() > 450 ? msg.substring(0, 450) : msg);
            throw ex;
        } finally {
            record.setCostMs((int) (System.currentTimeMillis() - start));
            try {
                operLogMapper.insert(record);
            } catch (Exception dbEx) {
                log.warn("写入操作审计日志失败: {}", dbEx.getMessage());
            }
        }
    }
}
