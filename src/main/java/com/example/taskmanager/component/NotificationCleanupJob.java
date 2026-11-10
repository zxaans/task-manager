package com.example.taskmanager.component;

import com.example.taskmanager.service.NotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 通知 90 天清理
 *
 * 按 created_at 删，未读也照删：未读通知不会因为没人点就永生，90 天是硬上限。
 * 分批删避免长事务，休满一批就继续下一批，最多 maxBatches 批。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "task.reminder.cleanup", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class NotificationCleanupJob {

    private final NotificationService notificationService;
    private final int batchSize;
    private final int maxBatches;

    public NotificationCleanupJob(
            NotificationService notificationService,
            @Value("${task.reminder.cleanup.batch-size:1000}") int batchSize,
            @Value("${task.reminder.cleanup.max-batches:10}") int maxBatches) {
        this.notificationService = notificationService;
        this.batchSize = Math.max(1, batchSize);
        this.maxBatches = Math.max(1, maxBatches);
    }

    @Scheduled(cron = "${task.reminder.cleanup.cron:0 40 3 * * *}")
    public void cleanup() {
        int total = 0;
        for (int i = 0; i < maxBatches; i++) {
            int deleted = notificationService.cleanupExpired(batchSize);
            total += deleted;
            if (deleted < batchSize) {
                break;
            }
        }
        if (total > 0) {
            log.info("通知清理完成: 删除 {} 行", total);
        } else {
            log.debug("通知清理完成: 没有可删的行");
        }
    }
}
