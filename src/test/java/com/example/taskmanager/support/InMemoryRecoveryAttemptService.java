package com.example.taskmanager.support;

import com.example.taskmanager.service.RecoveryAttemptService;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 恢复码限流的内存替身，只给测试用
 *
 * 不模拟 TTL：测试之间靠 resetAll 或独立用户名隔离。
 * 语义跟 Redis 实现一致（用户名 + IP 双维度、失败计数）。
 */
public class InMemoryRecoveryAttemptService implements RecoveryAttemptService {

    private final int maxAttempts;
    private final int ipMaxAttempts;
    private final Map<String, Integer> userFailures = new ConcurrentHashMap<>();
    private final Map<String, Integer> ipFailures = new ConcurrentHashMap<>();

    public InMemoryRecoveryAttemptService(int maxAttempts, int ipMaxAttempts) {
        this.maxAttempts = maxAttempts;
        this.ipMaxAttempts = ipMaxAttempts;
    }

    @Override
    public boolean isBlocked(String username, String clientIp) {
        if (userFailures.getOrDefault(normalize(username), 0) >= maxAttempts) {
            return true;
        }
        return clientIp != null && ipFailures.getOrDefault(clientIp, 0) >= ipMaxAttempts;
    }

    @Override
    public void recordFailure(String username, String clientIp) {
        userFailures.merge(normalize(username), 1, Integer::sum);
        if (clientIp != null) {
            ipFailures.merge(clientIp, 1, Integer::sum);
        }
    }

    @Override
    public void clear(String username) {
        userFailures.remove(normalize(username));
    }

    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    public void resetAll() {
        userFailures.clear();
        ipFailures.clear();
    }
}
