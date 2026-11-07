package com.example.taskmanager.service;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.service.impl.RedisRefreshGraceCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 宽限缓存的 Redis 实现
 *
 * 只验 key 形态和 TTL 来源，不连真 Redis；真机行为在集成测试里覆盖。
 */
class RedisRefreshGraceCacheTest {

    private ValueOperations<String, String> valueOperations;
    private RedisRefreshGraceCache cache;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        JwtProperties properties = new JwtProperties();
        properties.getRefresh().setGraceSeconds(5);
        cache = new RedisRefreshGraceCache(redisTemplate, properties);
    }

    @Test
    void putShouldWriteWithConfiguredTtl() {
        cache.put("family-1", "raw-token");

        verify(valueOperations).set("auth:refresh:grace:family-1", "raw-token", 5, TimeUnit.SECONDS);
    }

    @Test
    void getShouldReadByFamilyKey() {
        when(valueOperations.get("auth:refresh:grace:family-1")).thenReturn("raw-token");

        assertEquals("raw-token", cache.get("family-1"));
    }

    @Test
    void getShouldReturnNullWhenRedisFails() {
        when(valueOperations.get("auth:refresh:grace:family-1"))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertNull(cache.get("family-1"));
    }
}
