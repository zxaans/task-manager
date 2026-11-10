package com.example.taskmanager.support;

import com.example.taskmanager.service.PasswordVerifyLimiter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 二次验密限流的内存替身，只给测试用
 *
 * 不模拟 TTL，测试之间调 resetAll 清空。
 */
public class InMemoryPasswordVerifyLimiter implements PasswordVerifyLimiter {

    private final int maxAttempts;
    private final Map<Long, Integer> failures = new ConcurrentHashMap<>();

    public InMemoryPasswordVerifyLimiter(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    @Override
    public boolean isBlocked(Long userId) {
        return failures.getOrDefault(userId, 0) >= maxAttempts;
    }

    @Override
    public void recordFailure(Long userId) {
        failures.merge(userId, 1, Integer::sum);
    }

    @Override
    public void clear(Long userId) {
        failures.remove(userId);
    }

    public void resetAll() {
        failures.clear();
    }
}
