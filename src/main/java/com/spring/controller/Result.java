package com.spring.controller;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一响应结果封装
 */
@Schema(description = "统一响应结果")
public class Result<T> {
    @Schema(description = "状态码，200为成功", example = "200")
    private Integer code;      // 200成功，其他为错误码
    @Schema(description = "提示信息", example = "操作成功")
    private String message;    // 提示信息
    @Schema(description = "业务数据，具体结构见各接口说明")
    private T data;            // 真正的数据

    public static <T> Result<T> ok(T data) {
        Result<T> r = new Result<>();
        r.code = ResultCode.SUCCESS.getCode();
        r.message = ResultCode.SUCCESS.getMessage();
        r.data = data;
        return r;
    }

    public static <T> Result<T> ok() {
        return ok(null);
    }

    public static <T> Result<T> error(ResultCode resultCode) {
        Result<T> r = new Result<>();
        r.code = resultCode.getCode();
        r.message = resultCode.getMessage();
        return r;
    }

    public static <T> Result<T> error(Integer code, String message) {
        Result<T> r = new Result<>();
        r.code = code;
        r.message = message;
        return r;
    }

    public Integer getCode() {
        return code;
    }

    public void setCode(Integer code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }
}
