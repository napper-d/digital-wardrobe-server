package com.digitalwardrobe.common;

/**
 * 业务异常：由全局异常处理器转换为统一返回体。
 */
public class BizException extends RuntimeException {
    private final int code;
    private final transient Object data;

    public BizException(int code, String msg) {
        this(code, msg, null);
    }

    public BizException(int code, String msg, Object data) {
        super(msg);
        this.code = code;
        this.data = data;
    }

    public static BizException input(String field, String msg) {
        return new BizException(ErrorCode.INPUT_INVALID, msg, ErrorCode.field(field));
    }

    public static BizException input(String msg) {
        return new BizException(ErrorCode.INPUT_INVALID, msg, null);
    }

    public static BizException forbidden() {
        return new BizException(ErrorCode.FORBIDDEN, ErrorCode.FORBIDDEN_MSG);
    }

    public static BizException notFound(String msg) {
        return new BizException(ErrorCode.DATA_ERROR, msg);
    }

    public int getCode() {
        return code;
    }

    public Object getData() {
        return data;
    }
}
