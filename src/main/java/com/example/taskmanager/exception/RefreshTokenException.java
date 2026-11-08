package com.example.taskmanager.exception;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * refresh token 失败
 *
 * 和 BusinessException 分开，是因为 refresh 失败要返回 HTTP 401：
 * 前端拦截器只认 401 才会清会话跳登录；普通业务失败仍是 200 + code。
 *
 * 还带一个容易漏的副作用：实现里"先作废整条链、再抛这个异常"，
 * 所以事务边界必须标 @Transactional(noRollbackFor = RefreshTokenException.class)，
 * 否则刚打上的 revoked_at 会被回滚掉。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RefreshTokenException extends RuntimeException {

    /** 业务错误码，见 Constants.ErrorCode 的 3001x */
    private final int errorCode;

    public RefreshTokenException(int errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
