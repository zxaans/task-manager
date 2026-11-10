package com.example.taskmanager.service;

/**
 * 登录失败计数
 *
 * 只负责"这个用户名 / 这个来源 IP 最近失败了几次、是否该拦"，不碰密码校验本身。
 * 生产实现走 Redis，测试实现走内存，AuthServiceImpl 只依赖这个接口。
 *
 * 两个维度分开计数：
 *   用户名维度防单人爆破，阈值小（默认 5 次）；
 *   IP 维度防同一来源换着用户名撞库，阈值大（默认 20 次），
 *   否则公司/学校 NAT 后面一堆人共用一个出口 IP，正常用户会被连坐。
 * 两个维度任一超限都拦。
 */
public interface LoginAttemptService {

    /**
     * 该用户名或该来源 IP 是否已超过失败上限
     *
     * @param username 登录用户名
     * @param clientIp 客户端 IP，取不到时可传 null，此时只看用户名维度
     */
    boolean isBlocked(String username, String clientIp);

    /**
     * 记录一次登录失败，用户名和 IP 两个计数同时 +1
     *
     * @param username 登录用户名
     * @param clientIp 客户端 IP，可为 null
     */
    void recordFailure(String username, String clientIp);

    /**
     * 登录成功后清零该用户的失败计数
     *
     * 刻意不清 IP 计数：NAT 后面一个用户登录成功，不该顺手把别人的失败记录清掉。
     * IP 计数只能等 TTL 自然过期。
     */
    void clear(String username);
}
