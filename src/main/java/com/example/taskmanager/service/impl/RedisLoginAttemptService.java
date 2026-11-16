package com.example.taskmanager.service.impl;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.service.LoginAttemptService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 基于 Redis 的登录失败计数
 *
 * key 两种：auth:login:fail:u:{username} 与 auth:login:fail:ip:{ip}，值都是一个整数，
 * TTL 到点自动消失。成功登录删用户名 key；IP key 靠自然过期。
 * 失败次数达到上限后，后续请求在密码校验之前就被拦住。
 *
 * 和二次验密限流的 fail-open 不同，这里选择 fail-closed：
 *   黑名单本来就是 fail-closed，Redis 挂了登录后照样 503；
 *   登录放行只会留一个「能登录但什么都干不了」的假象，还把密码暴力破解的窗口一起打开。
 *   二次验密那道防线不一样——它拦的是改密码/删任务，fail-closed 会把正常操作一起卡死。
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
            // fail-closed：Redis 不可用时拒绝登录。token 黑名单本来就是 fail-closed，
            // 登录后照样 503，放行只会留一个「能登录但什么都干不了」的假象，
            // 还把密码暴力破解的窗口一起打开（限流写不进去）。
            log.error("登录限流查询失败，拒绝本次登录: {}", e.getMessage());
            throw new BusinessException(Constants.ErrorCode.AUTH_SERVICE_UNAVAILABLE,
                    "认证服务暂不可用，请稍后重试");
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
        // 这里只做 case fold。库是 utf8mb4_unicode_ci，重音、全角、ß 也会被当成同一个账号，
        // 但登录 DTO 已用 ^[a-zA-Z0-9_]+$ 白名单把这类输入挡在限流之前，
        // 所以 key 不需要模仿完整的 UCA 权重；见 LoginRequest.username。
        String normalized = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        return USER_KEY_PREFIX + normalized;
    }

    private String ipKey(String clientIp) {
        return IP_KEY_PREFIX + clientIp;
    }
}
