package com.example.taskmanager.service;

/**
 * 二次密码校验的失败计数
 *
 * 和登录限流分开计数：登录被锁不该连带把改密码也锁死，
 * 反过来在敏感操作里试密码也不该把正常登录机会耗光。
 *
 * key 维度是 userId 而不是用户名：这一步发生在已登录之后，
 * 攻击者手里已经有 token，用户名对他不是秘密，按 userId 记更直接。
 */
public interface PasswordVerifyLimiter {

    /** 该用户最近是不是已经把密码试错太多次 */
    boolean isBlocked(Long userId);

    /** 记录一次密码校验失败 */
    void recordFailure(Long userId);

    /** 校验成功后清零 */
    void clear(Long userId);
}
