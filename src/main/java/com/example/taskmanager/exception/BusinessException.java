package com.example.taskmanager.exception;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 业务异常基类
 * 所有业务逻辑异常都继承此类，区别于系统异常（如空指针、SQL异常等）
 * 
 * 设计意图：
 *   - 业务异常：参数校验失败、资源不存在、状态非法等，可预期、可处理
 *   - 系统异常：空指针、数据库连接失败、网络超时等，不可预期、需记录错误日志
 * 
 * 通过 errorCode 绑定具体错误码，GlobalExceptionHandler 统一处理
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class BusinessException extends RuntimeException {

    /**
     * 业务错误码
     * 对应 Constants.ErrorCode 中的定义
     */
    private final int errorCode;

    /**
     * 构造业务异常
     * 
     * @param errorCode 错误码
     * @param message 错误描述
     */
    public BusinessException(int errorCode, String message) {
        super(message);  // 父类保存错误消息
        this.errorCode = errorCode;
    }

    /**
     * 构造业务异常（使用预定义错误码枚举）
     * 
     * @param errorCode 错误码
     * @param args 消息格式化参数
     */
    public BusinessException(int errorCode, String messageFormat, Object... args) {
        super(String.format(messageFormat, args));
        this.errorCode = errorCode;
    }
}