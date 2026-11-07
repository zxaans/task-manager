package com.example.taskmanager.support;

import com.example.taskmanager.service.RefreshGraceCache;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 测试用宽限缓存
 *
 * 用过期时间戳模拟 TTL，不启动调度线程；和 InMemoryTokenBlacklistService 一个思路。
 */
public class InMemoryRefreshGraceCache implements RefreshGraceCache {

    private record Entry(String value, long expireAt) {
    }

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final long ttlMillis;

    public InMemoryRefreshGraceCache(long graceSeconds) {
        this.ttlMillis = graceSeconds * 1000;
    }

    @Override
    public void put(String familyId, String rawToken) {
        cache.put(familyId, new Entry(rawToken, System.currentTimeMillis() + ttlMillis));
    }

    @Override
    public String get(String familyId) {
        Entry entry = cache.get(familyId);
        if (entry == null) {
            return null;
        }
        if (entry.expireAt() <= System.currentTimeMillis()) {
            cache.remove(familyId);
            return null;
        }
        return entry.value();
    }

    @Override
    public void evict(String familyId) {
        cache.remove(familyId);
    }
}
