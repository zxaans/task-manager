package com.example.taskmanager.service;

import com.example.taskmanager.dto.AuthSession;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 同一张 refresh 票并发刷新
 *
 * 不加 @Transactional：要让两个线程各自拿到真实事务和连接，才能测出 FOR UPDATE。
 * 这条同时验证宽限缓存是写在事务提交之前的——写晚了，第二个线程拿到行锁后
 * 读不到缓存，会以 flaky 的方式回 30012。
 */
@SpringBootTest
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "jwt.refresh.cookie-secure=false"
})
class RefreshTokenConcurrencyTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final String username = "conc_" + UUID.randomUUID().toString().replace("-", "");

    @AfterEach
    void cleanup() {
        jdbcTemplate.update(
                "DELETE FROM refresh_token WHERE user_id IN (SELECT id FROM sys_user WHERE username = ?)",
                username);
        jdbcTemplate.update(
                "DELETE FROM task WHERE user_id IN (SELECT id FROM sys_user WHERE username = ?)",
                username);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username = ?", username);
    }

    @Test
    void twoConcurrentRefreshesShouldReturnSameNewToken() throws Exception {
        RegisterRequest request = new RegisterRequest();
        request.setUsername(username);
        request.setPassword("refresh123");
        AuthSession login = authService.register(request).session();
        String rawToken = login.refreshToken();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<AuthSession> first = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return authService.refresh(rawToken);
            });
            Future<AuthSession> second = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return authService.refresh(rawToken);
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            AuthSession a = first.get(15, TimeUnit.SECONDS);
            AuthSession b = second.get(15, TimeUnit.SECONDS);

            assertEquals(a.refreshToken(), b.refreshToken(),
                    "并发的第二个请求必须从宽限缓存拿回同一张新票");
            assertEquals(1, jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token "
                            + "WHERE user_id = (SELECT id FROM sys_user WHERE username = ?) "
                            + "AND rotated_at IS NULL",
                    Integer.class, username));
        } finally {
            pool.shutdownNow();
        }
    }
}
