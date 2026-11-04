package com.example.taskmanager.service.impl;

import com.example.taskmanager.service.TokenBlacklistService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 基于 Redis 的 token 黑名单
 *
 * 为什么只存 jti 不存整张 token：
 *   - jti 是 UUID，key 短；整张 token 有 200 多字节，没必要
 *   - jti 已经唯一标识一张 token，签名和过期由 JwtUtil 负责
 *
 * 为什么必须带 TTL：
 *   - token 过期后签名校验就会拒绝，黑名单再留着纯属占内存
 *   - TTL 取 token 剩余寿命，注销多少次都不会让黑名单无限长
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisTokenBlacklistService implements TokenBlacklistService {

    /** 统一前缀，方便在 redis-cli 里按 auth:blacklist:* 查看和清理 */
    private static final String KEY_PREFIX = "auth:blacklist:jti:";

    private final StringRedisTemplate redisTemplate;

    @Override
    public void revoke(String jti, long ttlSeconds) {
        // 已经过期的 token 没必要进黑名单，过滤器本来就会拒绝
        if (jti == null || jti.isBlank() || ttlSeconds <= 0) {
            return;
        }
        redisTemplate.opsForValue().set(key(jti), "1", ttlSeconds, TimeUnit.SECONDS);
        log.info("token 已加入黑名单: jti={}, ttl={}s", jti, ttlSeconds);
    }

    @Override
    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(key(jti)));
    }

    private String key(String jti) {
        return KEY_PREFIX + jti;
    }
}
