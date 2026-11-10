package com.example.taskmanager.service;

import com.example.taskmanager.support.TestTokenBlacklistConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * refresh token 全局清理
 *
 * 断言按 token_hash 定位自己插的行，不看总删除数：
 * 清理是全表扫描，开发库里别的用例残留的过期行也会被一并删掉。
 * 每个用法 @Transactional 回滚，不污染库。
 */
@SpringBootTest
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef"
})
class RefreshTokenCleanupTest {

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long anyUserId() {
        return jdbcTemplate.queryForObject("SELECT MIN(id) FROM sys_user", Long.class);
    }

    /**
     * 直接插行，跳过签发流程：这里只关心清理条件，不需要真实的 refresh 原串
     */
    private String insertRow(LocalDateTime expiresAt, LocalDateTime familyExpiresAt,
                             LocalDateTime rotatedAt, LocalDateTime revokedAt) {
        String hash = UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.update(
                "INSERT INTO refresh_token (user_id, token_hash, family_id, created_at, expires_at, "
                        + "family_expires_at, rotated_at, revoked_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                anyUserId(), hash.substring(0, 64), UUID.randomUUID().toString(),
                LocalDateTime.now(), expiresAt, familyExpiresAt, rotatedAt, revokedAt);
        return hash.substring(0, 64);
    }

    private int countByHash(String hash) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE token_hash = ?", Integer.class, hash);
    }

    @Test
    void deletesOnlyExpiredOrLongRevokedRows() {
        LocalDateTime now = LocalDateTime.now();

        String alive = insertRow(now.plusDays(3), now.plusDays(20), null, null);
        String expired = insertRow(now.minusDays(1), now.plusDays(20), null, null);
        String familyExpired = insertRow(now.plusDays(3), now.minusDays(1), null, null);
        String recentlyRevoked = insertRow(now.plusDays(3), now.plusDays(20), null, now.minusHours(1));
        String longRevoked = insertRow(now.plusDays(3), now.plusDays(20), null, now.minusDays(10));
        String rotatedButAlive = insertRow(now.plusDays(3), now.plusDays(20), now.minusMinutes(5), null);

        int deleted = refreshTokenService.cleanupExpired(1000);
        assertTrue(deleted >= 3, "至少应删掉本轮插入的 3 条过期/老作废行，实际 " + deleted);

        assertEquals(1, countByHash(alive), "未过期且未作废的行不能删");
        assertEquals(0, countByHash(expired), "单票过期要删");
        assertEquals(0, countByHash(familyExpired), "家族过期要删");
        assertEquals(1, countByHash(recentlyRevoked), "刚作废的行还在宽限期后窗口，不能删");
        assertEquals(0, countByHash(longRevoked), "作废超过一个滑动周期的行要删");
        assertEquals(1, countByHash(rotatedButAlive), "轮换过但票还没过期的行不能删");
    }

    @Test
    void respectsBatchSize() {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 5; i++) {
            insertRow(now.minusDays(1), now.plusDays(20), null, null);
        }

        int deleted = refreshTokenService.cleanupExpired(2);

        // 单次调用不能超过 batchSize，剩下的靠任务循环下一批
        assertEquals(2, deleted);
    }
}
