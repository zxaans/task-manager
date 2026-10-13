package com.example.taskmanager.common;

import com.example.taskmanager.constant.Constants;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 统一响应结果封装类
 * 所有 Controller 返回统一使用此格式，前端统一处理
 * 
 * @param <T> 数据泛型
 * 
 * 字段说明：
 *   code: 业务错误码，0=成功，非0=失败
 *   message: 提示信息，成功时为"success"，失败时为具体错误原因
 *   data: 业务数据，成功时返回具体数据，失败时通常为 null
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Result<T> {

    /**
     * 业务状态码
     * 0=成功，非0=失败（具体见 Constants.ErrorCode）
     */
    private int code;

    /**
     * 提示信息
     * 成功时固定 "success"，失败时返回具体错误描述
     */
    private String message;

    /**
     * 业务数据载体
     * 可为任意类型：实体对象、List、Map、分页对象等
     */
    private T data;

    /**
     * 成功响应（无数据）
     * 适用于删除、更新等不需要返回数据的操作
     * 
     * @param <T> 泛型
     * @return 成功结果
     */
    public static <T> Result<T> success() {
        return new Result<>(Constants.ErrorCode.SUCCESS, "success", null);
    }

    /**
     * 成功响应（带数据）
     * 适用于查询、新增等需要返回数据的操作
     * 
     * @param data 业务数据
     * @param <T> 泛型
     * @return 成功结果
     */
    public static <T> Result<T> success(T data) {
        return new Result<>(Constants.ErrorCode.SUCCESS, "success", data);
    }

    /**
     * 失败响应（自定义错误码和消息）
     * 
     * @param code 错误码
     * @param message 错误消息
     * @param <T> 泛型
     * @return 失败结果
     */
    public static <T> Result<T> fail(int code, String message) {
        return new Result<>(code, message, null);
    }

    /**
     * 失败响应（使用默认系统错误码）
     * 
     * @param message 错误消息
     * @param <T> 泛型
     * @return 失败结果
     */
    public static <T> Result<T> fail(String message) {
        return new Result<>(Constants.ErrorCode.SYSTEM_ERROR, message, null);
    }

    /**
     * 判断是否成功
     * 
     * @return true=成功 false=失败
     */
    public boolean isSuccess() {
        return this.code == Constants.ErrorCode.SUCCESS;
    }
}