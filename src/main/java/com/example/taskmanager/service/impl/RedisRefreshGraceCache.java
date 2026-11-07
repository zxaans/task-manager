package com.example.taskmanager.service.impl;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.service.RefreshGraceCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * Redis 宽限缓存
 *
 * key 按 family 存，值是一张可用的 refresh 原串，TTL 只有几秒。
 * 这里必须承认安全角色的变化：能读 Redis 的人在窗口内可以劫持会话，
 * 所以生产 Redis 至少要有密码、只绑内网或 localhost。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisRefreshGraceCache implements RefreshGraceCache {

    /** 统一前缀，方便在 redis-cli 里按 auth:refresh:grace:* 查看 */
    private static final String KEY_PREFIX = "auth:refresh:grace:";

    private final StringRedisTemplate redisTemplate;
    private final JwtProperties jwtProperties;

    @Override
    public void put(String familyId, String rawToken) {
        try {
            redisTemplate.opsForValue().set(
                    key(familyId), rawToken,
                    jwtProperties.getRefresh().getGraceSeconds(), TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            // 缓存写失败不影响正常轮换，只是并发宽限路径会退化成 30012
            log.warn("refresh 宽限缓存写入失败，familyId={}: {}", familyId, e.getMessage());
        }
    }

    @Override
    public String get(String familyId) {
        try {
            return redisTemplate.opsForValue().get(key(familyId));
        } catch (DataAccessException e) {
            log.warn("refresh 宽限缓存读取失败，familyId={}: {}", familyId, e.getMessage());
            return null;
        }
    }

    @Override
    public void evict(String familyId) {
        try {
            redisTemplate.delete(key(familyId));
        } catch (DataAccessException e) {
            log.warn("refresh 宽限缓存删除失败，familyId={}: {}", familyId, e.getMessage());
        }
    }

    private String key(String familyId) {
        return KEY_PREFIX + familyId;
    }
}
