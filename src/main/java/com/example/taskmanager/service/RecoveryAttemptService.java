package com.example.taskmanager.service;

/**
 * 恢复码尝试限流
 *
 * 和登录限流分开计数：登录被锁不该连带锁死找回密码。
 *
 * 语义与登录限流相反——这里是 **fail-open**：
 * Redis 不可用时放行。这条链路是让用户自救的，因为缓存挂了就把所有忘记密码的人
 * 关在门外，比被猜几次更糟；恢复码本身 99 bit 的熵也不靠限流来兜底。
 */
public interface RecoveryAttemptService {

    /**
     * 是否已被锁定（用户名或来源 IP 任一超限）
     */
    boolean isBlocked(String username, String clientIp);

    /**
     * 记一次失败；每次都续期，持续尝试就一直锁着
     */
    void recordFailure(String username, String clientIp);

    /**
     * 重置成功时清掉用户名计数，别让历史失败拖累下一次
     */
    void clear(String username);
}
