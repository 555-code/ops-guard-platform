package com.opsguard.common.exception;

import lombok.Getter;

/**
 * 可控业务异常（由全局异常处理器转换为对应状态码的 Result JSON）
 */
@Getter
public class BizException extends RuntimeException {

    private final int code;

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public BizException(String message) {
        this(400, message);
    }
}
