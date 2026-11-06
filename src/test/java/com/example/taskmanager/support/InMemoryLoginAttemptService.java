package com.example.taskmanager.support;

import com.example.taskmanager.service.LoginAttemptService;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录失败计数的内存替身，只给测试用。
 *
 * 不模拟 TTL：每个测试方法用独立用户名，或在 @BeforeEach 里 clear，
 * 这样不用等 15 分钟才能验证下一轮。
 */
public class InMemoryLoginAttemptService implements LoginAttemptService {

    private final int maxAttempts;
    private final Map<String, Integer> failures = new ConcurrentHashMap<>();

    public InMemoryLoginAttemptService(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    @Override
    public boolean isBlocked(String username) {
        return failures.getOrDefault(username, 0) >= maxAttempts;
    }

    @Override
    public void recordFailure(String username) {
        failures.merge(username, 1, Integer::sum);
    }

    @Override
    public void clear(String username) {
        failures.remove(username);
    }
}
