package com.example.taskmanager.support;

import com.example.taskmanager.service.TokenBlacklistService;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 测试用内存黑名单
 *
 * 只实现生产接口的行为，让集成测试不依赖本机 Redis 是否启动。
 * TTL 用过期时间戳模拟，不启动额外的调度线程。
 */
public class InMemoryTokenBlacklistService implements TokenBlacklistService {

    private final Map<String, Long> revoked = new ConcurrentHashMap<>();

    @Override
    public void revoke(String jti, long ttlSeconds) {
        if (jti == null || jti.isBlank() || ttlSeconds <= 0) {
            return;
        }
        revoked.put(jti, System.currentTimeMillis() + ttlSeconds * 1000);
    }

    @Override
    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        Long expireAt = revoked.get(jti);
        if (expireAt == null) {
            return false;
        }
        if (expireAt <= System.currentTimeMillis()) {
            revoked.remove(jti);
            return false;
        }
        return true;
    }
}
