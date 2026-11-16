package com.example.taskmanager.service;

import com.example.taskmanager.service.impl.RedisLoginAttemptService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Redis 登录限流实现的 key 断言。
 *
 * 集成测试里的 @Primary 是 InMemoryLoginAttemptService，归一化逻辑在替身里另写了一份；
 * 这个类直接测生产实现，防止有人删掉 toLowerCase/trim 而集成测试照样全绿。
 */
class RedisLoginAttemptServiceTest {

    @Test
    void allOperationsUseNormalizedUserKey() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);

        RedisLoginAttemptService service = new RedisLoginAttemptService(redis, 5, 20, 15);

        // 失败计数：去空白 + 转小写后写同一个 key
        service.recordFailure("  Alice  ", "1.2.3.4");
        verify(ops).increment("auth:login:fail:u:alice");
        verify(redis).expire("auth:login:fail:u:alice", 15, TimeUnit.MINUTES);

        // 查询：大小写变体读同一个 key
        when(ops.get("auth:login:fail:u:alice")).thenReturn(null);
        service.isBlocked(" ALICE ", null);
        verify(ops).get("auth:login:fail:u:alice");

        // 成功登录清计数：同样归一化
        service.clear("ALICE  ");
        verify(redis).delete("auth:login:fail:u:alice");
    }
}
