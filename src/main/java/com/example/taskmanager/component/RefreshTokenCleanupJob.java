package com.example.taskmanager.component;

import com.example.taskmanager.service.RefreshTokenService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * refresh token 老行清理
 *
 * 登录时的 cleanupForUser 只清当前用户，休眠账号的行会一直躺着，
 * 这个任务负责全局兜底。
 *
 * 分批删而不是一条 DELETE 清全表：一次删太多会长时间持锁，
 * 正好撞上白天的刷新请求就会拖慢登录态续期。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "auth.refresh-cleanup", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class RefreshTokenCleanupJob {

    private final RefreshTokenService refreshTokenService;
    private final int batchSize;
    private final int maxBatches;

    public RefreshTokenCleanupJob(
            RefreshTokenService refreshTokenService,
            @Value("${auth.refresh-cleanup.batch-size:2000}") int batchSize,
            @Value("${auth.refresh-cleanup.max-batches:10}") int maxBatches) {
        this.refreshTokenService = refreshTokenService;
        this.batchSize = Math.max(1, batchSize);
        this.maxBatches = Math.max(1, maxBatches);
    }

    @Scheduled(cron = "${auth.refresh-cleanup.cron:0 30 3 * * *}")
    public void cleanupExpiredTokens() {
        int total = 0;
        for (int i = 0; i < maxBatches; i++) {
            int deleted = refreshTokenService.cleanupExpired(batchSize);
            total += deleted;
            // 不足一批说明已经清完，提前退出，别让剩下的循环空跑
            if (deleted < batchSize) {
                break;
            }
        }
        if (total > 0) {
            log.info("refresh token 老行清理完成: 删除 {} 行", total);
        } else {
            log.debug("refresh token 老行清理完成: 没有可删的行");
        }
    }
}
