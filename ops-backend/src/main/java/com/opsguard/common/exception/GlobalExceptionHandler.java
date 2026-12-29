package com.opsguard.common.exception;

import com.opsguard.common.api.Result;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.io.IOException;
import java.util.stream.Collectors;

/**
 * 全局异常拦截器：对外返回清晰诊断信息，不泄露敏感内部堆栈或路径
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleSseClientAbort(AsyncRequestNotUsableException ex) {
        // 客户端主动取消 SSE 流式连接时静默结束，不写入误导性 ERROR 堆栈
        log.debug("客户端已断开异步/SSE连接: {}", ex.getMessage());
    }

    @ExceptionHandler(IOException.class)
    public Result<Void> handleIoException(IOException ex) {
        String msg = ex.getMessage() == null ? "" : ex.getMessage();
        if (msg.contains("Broken pipe") || msg.contains("中止了一个已建立的连接") || msg.contains("Connection reset")) {
            log.debug("客户端连接已重置: {}", msg);
            return null;
        }
        log.error("IO 异常", ex);
        return Result.fail(500, "网络或文件读写异常，请稍后重试");
    }

    @ExceptionHandler(BizException.class)
    public Result<Void> handleBizException(BizException ex) {
        return Result.fail(ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<Void> handleValidationException(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return Result.badRequest(msg.isEmpty() ? "请求参数校验失败" : msg);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public Result<Void> handleConstraintViolation(ConstraintViolationException ex) {
        return Result.badRequest(ex.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Void> handleUploadLimit(MaxUploadSizeExceededException ex) {
        return Result.fail(413, "上传文件超过大小限制（单文件最大 20MB）");
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> handleUnexpected(Exception ex) {
        log.error("未捕获系统异常", ex);
        return Result.fail(500, "系统内部处理失败，请稍后重试或联系管理员");
    }
}
