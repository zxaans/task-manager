package com.example.taskmanager.exception;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.constant.Constants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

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
        // 具体原因只进日志：框架抛出的消息可能带内部类名、解析细节，
        // 直接回给客户端等于免费做了一次错误堆栈指纹
        log.warn("非法参数: {}", e.getMessage());
        return Result.fail(Constants.ErrorCode.PARAM_ERROR, "参数不合法");
    }

    /**
     * 处理请求体解析失败（坏 JSON、字段类型不对）
     *
     * 这类是客户端输入问题，不该掉进 500 兜底。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<?> handleHttpMessageNotReadableException(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败: {}", e.getMostSpecificCause().getMessage());
        return Result.fail(Constants.ErrorCode.PARAM_ERROR, "请求体格式错误");
    }

    /**
     * 处理路径/查询参数类型不匹配，比如 /tasks/abc
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<?> handleMethodArgumentTypeMismatchException(MethodArgumentTypeMismatchException e) {
        log.warn("参数类型不正确: name={}, value={}", e.getName(), e.getValue());
        return Result.fail(Constants.ErrorCode.PARAM_ERROR, "参数类型不正确: " + e.getName());
    }

    /**
     * 处理静态资源 / 路由不存在
     *
     * Spring 6.1 把找不到资源包装成 NoResourceFoundException，
     * 不单独接住就会被 RuntimeException 兜底成 500。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<?> handleNoResourceFoundException(NoResourceFoundException e) {
        log.debug("资源不存在: {}", e.getResourcePath());
        return Result.fail(Constants.ErrorCode.NOT_FOUND, "资源不存在");
    }

    /**
     * refresh 失败必须是 401
     *
     * 前端拦截器只认 401 才会清会话跳登录；普通业务失败仍是 200 + code。
     * 这里必须排在 RuntimeException 兜底之前能命中（Spring 选中更具体的处理器，位置本身不敏感）。
     */
    @ExceptionHandler(RefreshTokenException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<?> handleRefreshTokenException(RefreshTokenException e) {
        return Result.fail(e.getErrorCode(), e.getMessage());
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