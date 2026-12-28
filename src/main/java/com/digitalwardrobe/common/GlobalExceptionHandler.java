package com.digitalwardrobe.common;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public Result<Object> handleBiz(BizException e, HttpServletRequest request) {
        if (e.getCode() >= 4000) {
            log.warn("业务异常 uri={} code={} msg={}", request.getRequestURI(), e.getCode(), e.getMessage());
        }
        return Result.fail(e.getCode(), e.getMessage(), e.getData());
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class, MissingServletRequestPartException.class})
    public Result<Object> handleBadRequest(Exception e, HttpServletRequest request) {
        log.warn("请求参数错误 uri={} err={}", request.getRequestURI(), e.getMessage());
        return Result.fail(ErrorCode.INPUT_INVALID, ErrorCode.INPUT_INVALID_MSG, null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Object> handleUploadSize(MaxUploadSizeExceededException e) {
        return Result.fail(ErrorCode.UPLOAD_FAILED, "照片大小不能超过 10 MB，请重新选择", null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public Result<Object> handleNoResource(NoResourceFoundException e) {
        return Result.fail(ErrorCode.DATA_ERROR, "接口不存在", null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public Result<Object> handleMethod(HttpRequestMethodNotSupportedException e) {
        return Result.fail(ErrorCode.INPUT_INVALID, "请求方式不支持", null);
    }

    @ExceptionHandler(Exception.class)
    public Result<Object> handleOther(Exception e, HttpServletRequest request) {
        log.error("系统异常 uri={} userId={}", request.getRequestURI(), UserContextHolder.getUserId(), e);
        return Result.fail(ErrorCode.SYSTEM_ERROR, ErrorCode.SYSTEM_ERROR_MSG, null);
    }
}
