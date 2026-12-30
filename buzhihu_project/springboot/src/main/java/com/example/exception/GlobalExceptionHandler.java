package com.example.exception;

import cn.hutool.log.Log;
import cn.hutool.log.LogFactory;
import com.example.common.Result;
import com.example.common.enums.ResultCodeEnum;
import jakarta.validation.ConstraintViolationException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;

import jakarta.servlet.http.HttpServletRequest;

@ControllerAdvice(basePackages="com.example.controller")
public class GlobalExceptionHandler {

    private static final Log log = LogFactory.get();


    //统一异常处理@ExceptionHandler,主要用于Exception
    @ExceptionHandler(Exception.class)
    @ResponseBody//返回json串
    public Result error(HttpServletRequest request, Exception e){
        log.error("异常信息：",e);
        return Result.error();
    }

    @ExceptionHandler(CustomException.class)
    @ResponseBody//返回json串
    public Result customError(HttpServletRequest request, CustomException e){
        return Result.error(e.getCode(), e.getMsg());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    @ResponseBody
    public Result bindError(BindException e) {
        FieldError fieldError = e.getFieldError();
        String message = fieldError == null ? "请求参数校验失败" : fieldError.getDefaultMessage();
        return Result.error(ResultCodeEnum.PARAM_ERROR.code, message);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseBody
    public Result constraintError(ConstraintViolationException e) {
        String message = e.getConstraintViolations().stream().findFirst()
                .map(v -> v.getMessage()).orElse("请求参数校验失败");
        return Result.error(ResultCodeEnum.PARAM_ERROR.code, message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseBody
    public Result unreadableBody(HttpMessageNotReadableException e) {
        return Result.error(ResultCodeEnum.PARAM_ERROR.code, "请求体格式错误");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    @ResponseBody
    public Result missingParameter(MissingServletRequestParameterException e) {
        return Result.error(ResultCodeEnum.PARAM_ERROR.code, "缺少请求参数：" + e.getParameterName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseBody
    public Result typeMismatch(MethodArgumentTypeMismatchException e) {
        return Result.error(ResultCodeEnum.PARAM_ERROR.code, "请求参数类型错误：" + e.getName());
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    @ResponseBody
    public Result missingPart(MissingServletRequestPartException e) {
        return Result.error(ResultCodeEnum.PARAM_ERROR.code, "缺少上传文件");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseBody
    public Result uploadTooLarge(MaxUploadSizeExceededException e) {
        return Result.error(ResultCodeEnum.PARAM_ERROR.code, "文件大小不能超过20MB");
    }
}
