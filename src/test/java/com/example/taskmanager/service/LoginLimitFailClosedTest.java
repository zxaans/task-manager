package com.example.taskmanager.service;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.service.impl.RedisLoginAttemptService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 登录限流在 Redis 不可用时的行为
 *
 * 以前是 fail-open（放行），现在改成 fail-closed（拒绝）：
 * token 黑名单本来就 fail-closed，放行只会留一个「能登录但什么都干不了」的假象，
 * 顺便把密码暴力破解的窗口打开。
 */
class LoginLimitFailClosedTest {

    @Test
    void redisDownShouldRejectLoginInsteadOfLettingItThrough() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        when(template.opsForValue()).thenThrow(new RedisConnectionFailureException("redis down"));

        RedisLoginAttemptService service = new RedisLoginAttemptService(template, 5, 20, 15);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.isBlocked("alice", "203.0.113.7"));
        assertEquals(Constants.ErrorCode.AUTH_SERVICE_UNAVAILABLE, e.getErrorCode());
    }
}
