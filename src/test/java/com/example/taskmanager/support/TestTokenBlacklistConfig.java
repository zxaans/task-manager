package com.example.taskmanager.support;

import com.example.taskmanager.service.LoginAttemptService;
import com.example.taskmanager.service.RefreshGraceCache;
import com.example.taskmanager.service.TokenBlacklistService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * 集成测试的黑名单替身
 *
 * 生产实现 RedisTokenBlacklistService 仍然是 Bean，但测试里 @Primary 会选中内存版，
 * 这样跑测试不要求本机 Redis 已启动。
 *
 * 顺手把初始 admin 的补建配置带进来，现有测试类不用逐个加 @Import。
 */
@TestConfiguration
@Import(TestAdminConfig.class)
public class TestTokenBlacklistConfig {

    @Bean
    @Primary
    public TokenBlacklistService inMemoryTokenBlacklistService() {
        return new InMemoryTokenBlacklistService();
    }

    /** 登录限流的内存替身，测试不依赖本机 Redis */
    @Bean
    @Primary
    public InMemoryLoginAttemptService inMemoryLoginAttemptService(
            @Value("${auth.login.max-attempts:5}") int maxAttempts,
            @Value("${auth.login.ip-max-attempts:20}") int ipMaxAttempts) {
        return new InMemoryLoginAttemptService(maxAttempts, ipMaxAttempts);
    }

    /** refresh 宽限缓存的内存替身，TTL 跟生产配置走 */
    @Bean
    @Primary
    public RefreshGraceCache inMemoryRefreshGraceCache(
            @Value("${jwt.refresh.grace-seconds:5}") long graceSeconds) {
        return new InMemoryRefreshGraceCache(graceSeconds);
    }

    /** 二次验密限流的内存替身，测试不依赖本机 Redis */
    @Bean
    @Primary
    public InMemoryPasswordVerifyLimiter inMemoryPasswordVerifyLimiter(
            @Value("${auth.password-verify.max-attempts:5}") int maxAttempts) {
        return new InMemoryPasswordVerifyLimiter(maxAttempts);
    }

    /** 恢复码限流的内存替身；fail-open 语义由生产实现负责，这里只需计数正确 */
    @Bean
    @Primary
    public InMemoryRecoveryAttemptService inMemoryRecoveryAttemptService(
            @Value("${auth.recovery.max-attempts:5}") int maxAttempts,
            @Value("${auth.recovery.ip-max-attempts:20}") int ipMaxAttempts) {
        return new InMemoryRecoveryAttemptService(maxAttempts, ipMaxAttempts);
    }
}
