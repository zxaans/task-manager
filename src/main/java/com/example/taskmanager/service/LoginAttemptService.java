package com.example.taskmanager.service;

/**
 * 登录失败计数
 *
 * 只负责"这个用户名最近失败了几次、是否该拦"，不碰密码校验本身。
 * 生产实现走 Redis，测试实现走内存，AuthServiceImpl 只依赖这个接口。
 */
public interface LoginAttemptService {

    /** 该用户名是否已超过失败上限 */
    boolean isBlocked(String username);

    /** 记录一次登录失败，达到上限后开始计时 */
    void recordFailure(String username);

    /** 登录成功后清零 */
    void clear(String username);
}
