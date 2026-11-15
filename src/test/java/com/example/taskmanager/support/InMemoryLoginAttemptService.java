package com.example.taskmanager.support;

import com.example.taskmanager.service.LoginAttemptService;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录失败计数的内存替身，只给测试用。
 *
 * 不模拟 TTL：每个测试方法用独立用户名，或在 @BeforeEach 里 clear/resetAll，
 * 这样不用等 15 分钟才能验证下一轮。
 *
 * 用户名和 IP 共用同一套计数，语义跟 Redis 实现保持一致；
 * 但 IP 计数没有 TTL，resetAll 是唯一清空手段——专门给打满 IP 上限的测试用。
 */
public class InMemoryLoginAttemptService implements LoginAttemptService {

    private final int maxAttempts;
    private final int ipMaxAttempts;
    private final Map<String, Integer> userFailures = new ConcurrentHashMap<>();
    private final Map<String, Integer> ipFailures = new ConcurrentHashMap<>();

    public InMemoryLoginAttemptService(int maxAttempts, int ipMaxAttempts) {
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

    /** 与生产实现一致：数据库用户名大小写不敏感，限流 key 也要归一化 */
    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    /** 清空所有用户名和 IP 计数，测试之间互不影响 */
    public void resetAll() {
        userFailures.clear();
        ipFailures.clear();
    }
}
