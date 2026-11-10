package com.example.taskmanager.service;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.service.impl.ReminderScanner;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import org.junit.jupiter.api.BeforeEach;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 提醒扫描
 *
 * 直接造 task 行，不经过接口：这里要测的是扫描本身的条件更新与顺序，
 * 不是任务创建的校验。
 */
@SpringBootTest
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + ReminderScannerTest.TEST_SECRET)
class ReminderScannerTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private ReminderScanner reminderScanner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanNotifications() {
        // 同一套库、同一事务：先把自己的通知清掉，断言不被别人干扰
        jdbcTemplate.update("DELETE FROM notification");
    }

    @Test
    void dueReminderShouldSendNotificationAndKeepRemindAt() {
        LocalDateTime remindAt = LocalDateTime.now().minusMinutes(1);
        long taskId = insertTask(remindAt);

        ReminderScanner.ScanResult result = reminderScanner.scanOnce();

        assertEquals(1, result.sent());
        assertEquals(0, result.expired());

        // 正常提醒：未读、reminded_at 打上、remind_at 保留给编辑弹窗回显
        assertEquals(1, countByTask(taskId, Constants.NotificationType.TASK_REMIND, false));
        assertNotNull(remindedAtOf(taskId));
        assertEquals(remindAt.withNano(0), remindAtOf(taskId).withNano(0));
    }

    @Test
    void futureReminderShouldNotBeSent() {
        insertTask(LocalDateTime.now().plusHours(1));

        ReminderScanner.ScanResult result = reminderScanner.scanOnce();

        assertEquals(0, result.sent());
        assertEquals(0, result.expired());
    }

    @Test
    void staleReminderShouldExpireAndWriteReadNotification() {
        LocalDateTime remindAt = LocalDateTime.now().minusHours(25);
        long taskId = insertTask(remindAt);

        ReminderScanner.ScanResult result = reminderScanner.scanOnce();

        assertEquals(1, result.expired());
        // 顺序硬约束：陈旧行同时满足两步的条件，第 1 步先清掉 remind_at，第 2 步落空
        assertEquals(0, result.sent());

        assertNull(remindAtOf(taskId), "作废要把 remind_at 清掉");
        assertEquals(1, countByTask(taskId, Constants.NotificationType.TASK_REMIND_MISSED, true));
        assertEquals(0, countByTask(taskId, Constants.NotificationType.TASK_REMIND, false));
    }

    @Test
    void scanningTwiceShouldNotDuplicateNotification() {
        insertTask(LocalDateTime.now().minusMinutes(1));

        reminderScanner.scanOnce();
        reminderScanner.scanOnce();

        // 第二次 reminded_at 已经不是 null，条件更新 0 行；就算条件漏了，唯一键也兜住
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = ?",
                Integer.class, Constants.NotificationType.TASK_REMIND));
    }

    @Test
    void doneTaskShouldNotBeSent() {
        LocalDateTime remindAt = LocalDateTime.now().minusMinutes(1);
        long taskId = insertTask(remindAt);
        jdbcTemplate.update("UPDATE task SET status = 2 WHERE id = ?", taskId);

        reminderScanner.scanOnce();

        assertEquals(0, countByTask(taskId, Constants.NotificationType.TASK_REMIND, false));
    }

    /* ---------------- 循环提醒 ---------------- */

    @Test
    void repeatReminderShouldFireWhenPointReached() {
        // 每天一轮、提前 1440 分钟：提醒点正好是今天 00:00，现在早已过
        long taskId = insertRepeatTask(1, java.time.LocalDate.now(), 1440);

        ReminderScanner.ScanResult result = reminderScanner.scanOnce();

        assertEquals(1, result.repeatSent());
        assertEquals(1, countByTask(taskId, Constants.NotificationType.TASK_REMIND, false));
    }

    @Test
    void repeatReminderShouldWaitBeforePoint() {
        // 每周、提前 60 分钟：下次重置在 7 天后，远没到
        long taskId = insertRepeatTask(7, java.time.LocalDate.now(), 60);

        ReminderScanner.ScanResult result = reminderScanner.scanOnce();

        assertEquals(0, result.repeatSent());
        assertEquals(0, countByTask(taskId, Constants.NotificationType.TASK_REMIND, false));
    }

    @Test
    void repeatReminderShouldSkipCompletedPeriod() {
        long taskId = insertRepeatTask(1, java.time.LocalDate.now(), 1440);
        Long userId = jdbcTemplate.queryForObject("SELECT user_id FROM task WHERE id = ?", Long.class, taskId);
        jdbcTemplate.update("INSERT INTO task_completion "
                        + "(task_id, user_id, period_start_date, completed_at) VALUES (?, ?, ?, NOW(3))",
                taskId, userId, java.time.LocalDate.now());

        ReminderScanner.ScanResult result = reminderScanner.scanOnce();

        assertEquals(0, result.repeatSent());
        assertEquals(0, countByTask(taskId, Constants.NotificationType.TASK_REMIND, false));
    }

    @Test
    void repeatReminderShouldDedupWithinSamePeriod() {
        long taskId = insertRepeatTask(1, java.time.LocalDate.now(), 1440);

        reminderScanner.scanOnce();
        reminderScanner.scanOnce();

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE task_id = ?", Integer.class, taskId));
    }

    /* ---------------- 工具 ---------------- */

    private long insertTask(LocalDateTime remindAt) {
        Long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM sys_user", Long.class);
        jdbcTemplate.update("INSERT INTO task "
                        + "(user_id, title, status, priority, remind_at, create_time, update_time) "
                        + "VALUES (?, ?, 0, 1, ?, NOW(), NOW())",
                userId, "扫描用例-" + UUID.randomUUID(), remindAt);
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM task", Long.class);
    }

    private long insertRepeatTask(int intervalDays, java.time.LocalDate anchor, int beforeMinutes) {
        Long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM sys_user", Long.class);
        jdbcTemplate.update("INSERT INTO task "
                        + "(user_id, title, status, priority, repeat_interval_days, repeat_anchor_date, "
                        + "remind_before_minutes, create_time, update_time) "
                        + "VALUES (?, ?, 0, 1, ?, ?, ?, NOW(), NOW())",
                userId, "循环扫描-" + UUID.randomUUID(), intervalDays, anchor, beforeMinutes);
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM task", Long.class);
    }

    private LocalDateTime remindAtOf(long taskId) {
        return jdbcTemplate.queryForObject("SELECT remind_at FROM task WHERE id = ?",
                LocalDateTime.class, taskId);
    }

    private LocalDateTime remindedAtOf(long taskId) {
        return jdbcTemplate.queryForObject("SELECT reminded_at FROM task WHERE id = ?",
                LocalDateTime.class, taskId);
    }

    private int countByTask(long taskId, String type, boolean read) {
        String sql = "SELECT COUNT(*) FROM notification WHERE task_id = ? AND type = ? AND read_at IS "
                + (read ? "NOT NULL" : "NULL");
        return jdbcTemplate.queryForObject(sql, Integer.class, taskId, type);
    }
}
