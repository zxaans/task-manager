package com.example.taskmanager.support;

import com.example.taskmanager.service.TokenBlacklistService;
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
}
