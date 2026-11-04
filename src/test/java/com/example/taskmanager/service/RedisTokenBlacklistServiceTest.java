package com.example.taskmanager.service;

import com.example.taskmanager.service.impl.RedisTokenBlacklistService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * RedisTokenBlacklistService 单元测试
 *
 * 不连真 Redis：这里关心的是"写的 key 对不对、TTL 有没有带上"，
 * 连真实 Redis 的行为由集成测试和真机验证覆盖。
 */
@ExtendWith(MockitoExtension.class)
class RedisTokenBlacklistServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private RedisTokenBlacklistService tokenBlacklistService;

    @Test
    void revokeShouldWriteJtiWithRemainingTtl() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        tokenBlacklistService.revoke("jti-abc", 120);

        verify(valueOperations).set("auth:blacklist:jti:jti-abc", "1", 120, TimeUnit.SECONDS);
    }

    @Test
    void revokeWithZeroTtlShouldDoNothing() {
        tokenBlacklistService.revoke("jti-abc", 0);

        verifyNoInteractions(redisTemplate);
    }

    @Test
    void isRevokedShouldReturnTrueWhenKeyExists() {
        when(redisTemplate.hasKey("auth:blacklist:jti:jti-abc")).thenReturn(true);

        assertTrue(tokenBlacklistService.isRevoked("jti-abc"));
    }

    @Test
    void isRevokedShouldReturnFalseWhenKeyMissing() {
        when(redisTemplate.hasKey("auth:blacklist:jti:jti-abc")).thenReturn(false);

        assertFalse(tokenBlacklistService.isRevoked("jti-abc"));
    }

    @Test
    void blankJtiShouldNeverTouchRedis() {
        assertFalse(tokenBlacklistService.isRevoked(null));
        assertFalse(tokenBlacklistService.isRevoked("  "));

        verify(redisTemplate, never()).hasKey(anyString());
        verify(redisTemplate, never()).opsForValue();
        verify(valueOperations, never()).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));
    }
}
