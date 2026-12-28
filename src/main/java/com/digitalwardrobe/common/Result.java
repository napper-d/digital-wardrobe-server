package com.digitalwardrobe.common;

/**
 * 统一返回体：code 为 1 表示成功，2xxx 用户输入错误，3xxx 数据访问错误，4xxx 接口调用错误，5xxx 权限错误，6xxx 系统错误。
 */
public class Result<T> {
    private int code;
    private String msg;
    private T data;

    public Result() {
    }

    public Result(int code, String msg, T data) {
        this.code = code;
        this.msg = msg;
        this.data = data;
    }

    public static <T> Result<T> ok(T data) {
        return new Result<>(1, "success", data);
    }

    public static <T> Result<T> ok() {
        return new Result<>(1, "success", null);
    }

    public static <T> Result<T> fail(int code, String msg, T data) {
        return new Result<>(code, msg, data);
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }
}
