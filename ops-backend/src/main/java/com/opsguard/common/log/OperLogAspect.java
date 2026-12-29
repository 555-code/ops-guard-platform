package com.opsguard.common.log;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.security.LoginUser;
import com.opsguard.common.security.UserContext;
import com.opsguard.system.entity.SysOperLog;
import com.opsguard.system.mapper.SysOperLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 操作审计日志切面：记录接口耗时、操作人、脱敏后的参数与异常摘要，绝不记录敏感口令或二进制文件体
 */
@Slf4j
@Aspect
@Component
public class OperLogAspect {

    private static final Pattern SENSITIVE_FIELD_PATTERN = Pattern.compile(
            "(\"(?:password|oldPassword|newPassword|passwordHash|token|secret|apiKey|authorization)\"\\s*:\\s*\")[^\"]*(\")",
            Pattern.CASE_INSENSITIVE
    );

    private final SysOperLogMapper operLogMapper;
    private final ObjectMapper objectMapper;

    public OperLogAspect(SysOperLogMapper operLogMapper, ObjectMapper objectMapper) {
        this.operLogMapper = operLogMapper;
        this.objectMapper = objectMapper;
    }

    @Around("@annotation(operLog)")
    public Object around(ProceedingJoinPoint joinPoint, OperLog operLog) throws Throwable {
        long start = System.currentTimeMillis();
        SysOperLog record = new SysOperLog();
        record.setModuleName(operLog.module());
        record.setActionDesc(operLog.action());
        record.setCreatedAt(LocalDateTime.now());
        record.setRequestParams(serializeSafeParams(joinPoint.getArgs()));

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
            // 登录接口执行完成后从返回体中补充操作人信息（登录前不走 JWT 拦截器）
            if (record.getUsername() == null) {
                LoginUser afterUser = UserContext.get();
                if (afterUser != null) {
                    record.setUserId(afterUser.getUserId());
                    record.setUsername(afterUser.getUsername());
                } else {
                    fillLoginUserFromResult(result, record);
                }
            }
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

    private String serializeSafeParams(Object[] args) {
        if (args == null || args.length == 0) {
            return null;
        }
        List<Object> safeArgs = new ArrayList<>();
        for (Object arg : args) {
            if (arg == null
                    || arg instanceof HttpServletRequest
                    || arg instanceof HttpServletResponse
                    || arg instanceof BindingResult) {
                continue;
            }
            if (arg instanceof MultipartFile file) {
                safeArgs.add("[file:" + file.getOriginalFilename() + ", size=" + file.getSize() + "]");
            } else {
                safeArgs.add(arg);
            }
        }
        if (safeArgs.isEmpty()) {
            return null;
        }
        try {
            String raw = objectMapper.writeValueAsString(safeArgs);
            String masked = SENSITIVE_FIELD_PATTERN.matcher(raw).replaceAll("$1***$2");
            return masked.length() > 900 ? masked.substring(0, 900) + "..." : masked;
        } catch (Exception ex) {
            return "[unserializable]";
        }
    }

    @SuppressWarnings("unchecked")
    private void fillLoginUserFromResult(Object result, SysOperLog record) {
        if (!(result instanceof com.opsguard.common.api.Result<?> res)) {
            return;
        }
        Object data = res.getData();
        if (!(data instanceof java.util.Map<?, ?> dataMap)) {
            return;
        }
        Object userObj = dataMap.get("user");
        if (userObj instanceof java.util.Map<?, ?> userMap) {
            Object idVal = userMap.get("id");
            Object unameVal = userMap.get("username");
            if (idVal instanceof Number n) {
                record.setUserId(n.longValue());
            }
            if (unameVal != null) {
                record.setUsername(String.valueOf(unameVal));
            }
        }
    }
}
