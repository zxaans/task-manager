package com.example.taskmanager.service.impl;

import com.example.taskmanager.service.PasswordVerifyLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 二次密码校验失败计数（Redis）
 *
 * key 形如 auth:verify:fail:{userId}，只存一个整数，TTL 到点自动消失。
 *
 * fail-open：Redis 挂了就放行，只打 WARN。
 * 这一步防的是"token 被偷之后无限试密码"，不是鉴权本身；
 * 为了它把改密码、删任务这些正常操作一起卡死，等于用可用性换一个附加防线。
 * 和 token 黑名单的 fail-closed 是两码事，别改成一样。
 */
@Slf4j
@Service
public class RedisPasswordVerifyLimiter implements PasswordVerifyLimiter {

    private static final String KEY_PREFIX = "auth:verify:fail:";

    private final StringRedisTemplate redisTemplate;
    private final int maxAttempts;
    private final long lockMinutes;

    public RedisPasswordVerifyLimiter(
            StringRedisTemplate redisTemplate,
            @Value("${auth.password-verify.max-attempts:5}") int maxAttempts,
            @Value("${auth.password-verify.lock-minutes:15}") long lockMinutes) {
        this.redisTemplate = redisTemplate;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.lockMinutes = Math.max(1, lockMinutes);
    }

    @Override
    public boolean isBlocked(Long userId) {
        try {
            String value = redisTemplate.opsForValue().get(key(userId));
            return value != null && Integer.parseInt(value) >= maxAttempts;
        } catch (RuntimeException e) {
            log.warn("二次验密限流查询失败，本次放行: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public void recordFailure(Long userId) {
        try {
            String key = key(userId);
            Long count = redisTemplate.opsForValue().increment(key);
            // 每次失败都续期：持续尝试就一直锁着
            redisTemplate.expire(key, lockMinutes, TimeUnit.MINUTES);
            log.info("二次验密失败计数: userId={}, count={}", userId, count);
        } catch (RuntimeException e) {
            log.warn("二次验密失败计数写入失败: {}", e.getMessage());
        }
    }

    @Override
    public void clear(Long userId) {
        try {
            redisTemplate.delete(key(userId));
        } catch (RuntimeException e) {
            log.warn("二次验密计数清理失败: {}", e.getMessage());
        }
    }

    private String key(Long userId) {
        return KEY_PREFIX + userId;
    }
}
