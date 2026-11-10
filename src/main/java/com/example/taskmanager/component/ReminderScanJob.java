package com.example.taskmanager.component;

import com.example.taskmanager.service.impl.ReminderScanner;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 提醒扫描调度
 *
 * 默认 60 秒一轮；关掉用 task.reminder.scan-enabled=false。
 * 扫描逻辑本身在 ReminderScanner 里，这里只负责按点叫它。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "task.reminder", name = "scan-enabled",
        havingValue = "true", matchIfMissing = true)
public class ReminderScanJob {

    private final ReminderScanner reminderScanner;

    public ReminderScanJob(ReminderScanner reminderScanner) {
        this.reminderScanner = reminderScanner;
    }

    @Scheduled(fixedDelayString = "${task.reminder.scan-interval-ms:60000}")
    public void scan() {
        try {
            ReminderScanner.ScanResult result = reminderScanner.scanOnce();
            if (result.expired() > 0 || result.sent() > 0 || result.repeatSent() > 0) {
                log.info("提醒扫描完成: 作废 {} 条, 一次性发出 {} 条, 循环发出 {} 条",
                        result.expired(), result.sent(), result.repeatSent());
            }
        } catch (RuntimeException e) {
            // 调度线程里抛异常会静默终止后续执行，必须自己兜住
            log.error("提醒扫描失败: {}", e.getMessage(), e);
        }
    }
}
