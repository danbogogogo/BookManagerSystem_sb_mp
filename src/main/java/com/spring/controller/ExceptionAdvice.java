package com.spring.controller;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.NotRoleException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * 全局异常处理。
 *
 * 约定：所有响应都走 Result（code/message/data），HTTP 状态码统一 200，
 * 业务状态由 body 里的 code 表示：
 *   200 成功 / 400 业务或参数错误 / 401 未登录 / 404 资源不存在 / 500 服务端异常
 *
 * 这样前端只需要一个解析函数，不用判断 HTTP 状态码，也不用担心 res.json() 崩掉。
 */
@RestControllerAdvice
public class ExceptionAdvice {

    private static final Logger log = LoggerFactory.getLogger(ExceptionAdvice.class);



    /** @RequestBody + @Valid 校验失败 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<?> handleValidException(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return Result.error(400, msg);
    }

    /** 方法参数上直接写的 @NotBlank / @Min 这类校验失败（@Validated 在类上时走这里） */
    @ExceptionHandler(ConstraintViolationException.class)
    public Result<?> handleConstraintViolation(ConstraintViolationException e) {
        String msg = e.getConstraintViolations().stream()
                .map(v -> v.getMessage())
                .collect(Collectors.joining("；"));
        return Result.error(400, msg);
    }

    /** 请求体不是合法 JSON，或者字段类型对不上 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public Result<?> handleNotReadable(HttpMessageNotReadableException e) {
        return Result.error(400, "请求体格式错误，请检查 JSON");
    }

    /** 未登录 / token 无效 / token 过期（重启服务后内存会话清空也会走到这里） */
    @ExceptionHandler(NotLoginException.class)
    public Result<?> handleNotLogin(NotLoginException e) {
        return Result.error(401, "未登录或登录已过期，请重新登录");
    }

    /** 权限不足：@SaCheckPermission 校验失败 */
    @ExceptionHandler(NotPermissionException.class)
    public Result<?> handleNotPermission(NotPermissionException e) {
        return Result.error(ResultCode.FORBIDDEN);
    }

    /** 角色不足：@SaCheckRole 校验失败 */
    @ExceptionHandler(NotRoleException.class)
    public Result<?> handleNotRole(NotRoleException e) {
        return Result.error(ResultCode.FORBIDDEN);
    }



    /** 少传了必要的查询参数，例如 DELETE /book 没带 id */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public Result<?> handleMissingParam(MissingServletRequestParameterException e) {
        return Result.error(400, "缺少参数：" + e.getParameterName());
    }

    /** 业务异常：图书不存在、已被借出、超出借阅上限…… */
    @ExceptionHandler(BusinessException.class)
    public Result<?> handleBusinessException(BusinessException e) {
        return Result.error(400, e.getMessage());
    }



    /** 访问了不存在的静态资源或接口，返回 404 而不是被兜底成 500 */
    @ExceptionHandler(NoResourceFoundException.class)
    public Result<?> handleNoResource(NoResourceFoundException e) {
        return Result.error(404, "请求的资源不存在：" + e.getResourcePath());
    }

    /** 兜底：接住所有没被上面接住的异常（数据库挂了、唯一索引冲突等） */
    @ExceptionHandler(Exception.class)
    public Result<?> handleException(Exception e) {
        log.error("未处理异常", e);   // 堆栈只写日志，不返回给前端，保证返回结构始终统一
        return Result.error(500, "系统繁忙，请稍后重试");
    }
}
