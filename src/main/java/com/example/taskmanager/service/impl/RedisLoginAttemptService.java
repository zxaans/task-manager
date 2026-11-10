package com.example.taskmanager.service.impl;

import com.example.taskmanager.service.LoginAttemptService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 基于 Redis 的登录失败计数
 *
 * key 两种：auth:login:fail:u:{username} 与 auth:login:fail:ip:{ip}，值都是一个整数，
 * TTL 到点自动消失。成功登录删用户名 key；IP key 靠自然过期。
 * 失败次数达到上限后，后续请求在密码校验之前就被拦住。
 *
 * 和 token 黑名单不同，这里选择 fail-open：
 *   黑名单漏放会让注销的 token 复活，必须 fail-closed；
 *   限流只是防爆破的附加防线，Redis 挂了还把人锁在门外，等于自己制造故障。
 */
@Slf4j
@Service
public class RedisLoginAttemptService implements LoginAttemptService {

    private static final String USER_KEY_PREFIX = "auth:login:fail:u:";
    private static final String IP_KEY_PREFIX = "auth:login:fail:ip:";

    private final StringRedisTemplate redisTemplate;
    private final int maxAttempts;
    private final int ipMaxAttempts;
    private final long lockMinutes;

    public RedisLoginAttemptService(
            StringRedisTemplate redisTemplate,
            @Value("${auth.login.max-attempts:5}") int maxAttempts,
            @Value("${auth.login.ip-max-attempts:20}") int ipMaxAttempts,
            @Value("${auth.login.lock-minutes:15}") long lockMinutes) {
        this.redisTemplate = redisTemplate;
        this.maxAttempts = Math.max(1, maxAttempts);
        // 不在这里替用户钳制 IP 阈值：配置写多少就是多少，压小了在 yml 里看得见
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
            log.warn("登录限流查询失败，本次放行: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public void recordFailure(String username, String clientIp) {
        try {
            Long userCount = increment(userKey(username));
            log.info("登录失败计数: username={}, count={}", username, userCount);
            if (clientIp != null) {
                increment(ipKey(clientIp));
            }
        } catch (RuntimeException e) {
            log.warn("登录失败计数写入失败: {}", e.getMessage());
        }
    }

    @Override
    public void clear(String username) {
        try {
            redisTemplate.delete(userKey(username));
        } catch (RuntimeException e) {
            log.warn("登录失败计数清理失败: {}", e.getMessage());
        }
    }

    private boolean overLimit(String key, int limit) {
        String value = redisTemplate.opsForValue().get(key);
        return value != null && Integer.parseInt(value) >= limit;
    }

    private Long increment(String key) {
        Long count = redisTemplate.opsForValue().increment(key);
        // 每次失败都续期：持续攻击就一直锁着，不会打满 15 分钟后重新获得机会
        redisTemplate.expire(key, lockMinutes, TimeUnit.MINUTES);
        return count;
    }

    private String userKey(String username) {
        return USER_KEY_PREFIX + (username == null ? "" : username);
    }

    private String ipKey(String clientIp) {
        return IP_KEY_PREFIX + clientIp;
    }
}
