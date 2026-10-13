package com.example.taskmanager.exception;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.constant.Constants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.stream.Collectors;

/**
 * 全局异常处理器
 * 
 * @RestControllerAdvice = @ControllerAdvice + @ResponseBody
 *   - 捕获全局异常
 *   - 自动将返回值序列化为 JSON
 * 
 * 处理原则：
 *   1. 业务异常：返回友好错误信息，不记录错误堆栈
 *   2. 参数校验异常：返回详细字段错误信息
 *   3. 系统异常：记录完整错误堆栈，返回通用错误提示
 * 
 * 使用 @Slf4j 自动生成 log 变量
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 处理业务异常
     * 
     * @param e 业务异常
     * @return 统一错误响应
     */
    @ExceptionHandler(BusinessException.class)
    @ResponseStatus(HttpStatus.OK)  // 业务异常返回 200，前端通过 code 判断成功失败
    public Result<?> handleBusinessException(BusinessException e) {
        // 业务异常不打印堆栈，只记录警告日志
        log.warn("业务异常: code={}, message={}", e.getErrorCode(), e.getMessage());
        return Result.fail(e.getErrorCode(), e.getMessage());
    }

    /**
     * 处理 @Valid / @Validated 校验异常（表单/JSON 参数）
     * 
     * @param e 参数校验异常
     * @return 参数错误响应
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<?> handleMethodArgumentNotValidException(MethodArgumentNotValidException e) {
        // 收集所有字段错误信息
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        log.warn("参数校验失败: {}", message);
        return Result.fail(Constants.ErrorCode.PARAM_ERROR, "参数校验失败: " + message);
    }

    /**
     * 处理 BindException（表单绑定异常）
     * 
     * @param e 绑定异常
     * @return 参数错误响应
     */
    @ExceptionHandler(BindException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<?> handleBindException(BindException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        log.warn("参数绑定失败: {}", message);
        return Result.fail(Constants.ErrorCode.PARAM_ERROR, "参数绑定失败: " + message);
    }

    /**
     * 处理 ConstraintViolationException（方法参数/返回值校验异常）
     * 
     * @param e 约束违反异常
     * @return 参数错误响应
     */
    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<?> handleConstraintViolationException(ConstraintViolationException e) {
        String message = e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("; "));
        log.warn("约束校验失败: {}", message);
        return Result.fail(Constants.ErrorCode.PARAM_ERROR, "约束校验失败: " + message);
    }

    /**
     * 处理非法参数异常
     * 
     * @param e 非法参数异常
     * @return 参数错误响应
     */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<?> handleIllegalArgumentException(IllegalArgumentException e) {
        log.warn("非法参数: {}", e.getMessage());
        return Result.fail(Constants.ErrorCode.PARAM_ERROR, e.getMessage());
    }

    /**
     * 处理空指针异常
     * 
     * @param e 空指针异常
     * @return 系统错误响应
     */
    @ExceptionHandler(NullPointerException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<?> handleNullPointerException(NullPointerException e) {
        log.error("空指针异常", e);  // 记录完整堆栈
        return Result.fail(Constants.ErrorCode.SYSTEM_ERROR, "系统内部错误，请联系管理员");
    }

    /**
     * 处理运行时异常（兜底）
     * 
     * @param e 运行时异常
     * @return 系统错误响应
     */
    @ExceptionHandler(RuntimeException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<?> handleRuntimeException(RuntimeException e) {
        log.error("运行时异常", e);  // 记录完整堆栈
        return Result.fail(Constants.ErrorCode.SYSTEM_ERROR, "系统内部错误，请联系管理员");
    }

    /**
     * 处理所有未捕获异常（最终兜底）
     * 
     * @param e 未知异常
     * @return 系统错误响应
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<?> handleException(Exception e) {
        log.error("未知异常", e);  // 记录完整堆栈
        return Result.fail(Constants.ErrorCode.SYSTEM_ERROR, "系统内部错误，请联系管理员");
    }
}