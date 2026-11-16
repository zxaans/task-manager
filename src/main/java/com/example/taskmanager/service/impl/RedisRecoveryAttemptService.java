package com.example.taskmanager.service.impl;

import com.example.taskmanager.service.RecoveryAttemptService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 基于 Redis 的恢复码尝试计数（fail-open）
 *
 * key：auth:recovery:fail:u:{username}、auth:recovery:fail:ip:{ip}，
 * 与登录限流的 key 完全分开，互不影响。
 *
 * 所有 Redis 操作都吞异常放行：这是自助恢复链路，缓存故障不该让忘记密码的人
 * 一起被锁在门外。恢复码 99 bit 的熵本身就不依赖限流。
 */
@Slf4j
@Service
public class RedisRecoveryAttemptService implements RecoveryAttemptService {

    private static final String USER_KEY_PREFIX = "auth:recovery:fail:u:";
    private static final String IP_KEY_PREFIX = "auth:recovery:fail:ip:";

    private final StringRedisTemplate redisTemplate;
    private final int maxAttempts;
    private final int ipMaxAttempts;
    private final long lockMinutes;

    public RedisRecoveryAttemptService(
            StringRedisTemplate redisTemplate,
            @Value("${auth.recovery.max-attempts:5}") int maxAttempts,
            @Value("${auth.recovery.ip-max-attempts:20}") int ipMaxAttempts,
            @Value("${auth.recovery.lock-minutes:15}") long lockMinutes) {
        this.redisTemplate = redisTemplate;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.ipMaxAttempts = Math.max(1, ipMaxAttempts);
        this.lockMinutes = Math.max(1, lockMinutes);
    }

    @Override
    public boolean isBlocked(String username, String clientIp) {
        try {
            if (overLimit(userKey(username), maxAttempts)) {
                return true;
            }
            return clientIp != null && overLimit(ipKey(clientIp), ipMaxAttempts);
        } catch (RuntimeException e) {
            log.warn("恢复码限流查询失败，放行: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public void recordFailure(String username, String clientIp) {
        try {
            increment(userKey(username));
            if (clientIp != null) {
                increment(ipKey(clientIp));
            }
        } catch (RuntimeException e) {
            log.warn("恢复码失败计数写入失败，忽略: {}", e.getMessage());
        }
    }

    @Override
    public void clear(String username) {
        try {
            redisTemplate.delete(userKey(username));
        } catch (RuntimeException e) {
            log.warn("恢复码失败计数清理失败，忽略: {}", e.getMessage());
        }
    }

    private boolean overLimit(String key, int limit) {
        String value = redisTemplate.opsForValue().get(key);
        return value != null && Integer.parseInt(value) >= limit;
    }

    private void increment(String key) {
        redisTemplate.opsForValue().increment(key);
        // 每次失败都续期：持续尝试就一直锁着
        redisTemplate.expire(key, lockMinutes, TimeUnit.MINUTES);
    }

    /** 库是 _ci，key 也跟着 case fold，否则同一账号能拿到两套计数 */
    private String userKey(String username) {
        String normalized = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        return USER_KEY_PREFIX + normalized;
    }

    private String ipKey(String clientIp) {
        return IP_KEY_PREFIX + clientIp;
    }
}
