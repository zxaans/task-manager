package com.example.taskmanager.service.impl;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.Notification;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.mapper.NotificationMapper;
import com.example.taskmanager.mapper.TaskMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 提醒扫描
 *
 * 每轮两步，顺序是硬约束：
 *   1. 先作废超过 24 小时的陈旧提醒
 *   2. 再发作到点的
 * 超过 24 小时的行同时满足两步的查询条件（第 2 步没有下限），
 * 靠第 1 步先清掉 remind_at、让第 2 步条件更新落空来保证"作废优先"。
 * 顺序一换，陈旧行会被当成正常提醒补发。
 *
 * 每条一个独立事务：插通知失败只回滚这一条，下轮重试；
 * 单条持续失败要跳过继续，不能让毒丸卡在队首把后面的提醒全饿死。
 */
@Slf4j
@Service
public class ReminderScanner {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final TaskMapper taskMapper;
    private final NotificationMapper notificationMapper;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final int batchSize;

    public ReminderScanner(TaskMapper taskMapper,
                           NotificationMapper notificationMapper,
                           Clock clock,
                           PlatformTransactionManager transactionManager,
                           @Value("${task.reminder.batch-size:100}") int batchSize) {
        this.taskMapper = taskMapper;
        this.notificationMapper = notificationMapper;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.batchSize = Math.max(1, batchSize);
    }

    /**
     * 跑一轮扫描
     *
     * @return 本轮各处理了多少（调试用）
     */
    public ScanResult scanOnce() {
        LocalDateTime now = LocalDateTime.now(clock);
        int expired = expireStale(now);
        int sent = sendDue(now);
        return new ScanResult(expired, sent);
    }

    private int expireStale(LocalDateTime now) {
        LocalDateTime cutoff = now.minusHours(Constants.Reminder.EXPIRE_HOURS);
        List<Task> rows = taskMapper.selectExpiredReminders(cutoff, batchSize);
        int done = 0;
        for (Task row : rows) {
            try {
                transactionTemplate.executeWithoutResult(status -> expireOne(row, now));
                done++;
            } catch (RuntimeException e) {
                // 单条失败只记日志继续：一条持续失败的 INSERT 不能拖住整轮
                log.warn("作废提醒失败，跳过: taskId={}, err={}", row.getId(), e.getMessage());
            }
        }
        return done;
    }

    private void expireOne(Task row, LocalDateTime now) {
        int claimed = taskMapper.claimExpired(row.getId(), row.getRemindAt());
        if (claimed == 0) {
            // 期间被改时间、被完成、被转循环，或者别的实例先处理了
            return;
        }

        LocalDateTime remindAt = row.getRemindAt();
        notificationMapper.insertIgnore(Notification.builder()
                .userId(row.getUserId())
                .taskId(row.getId())
                .type(Constants.NotificationType.TASK_REMIND_MISSED)
                .title("提醒已作废")
                .content("任务「" + row.getTitle() + "」的提醒时间 "
                        + TIME_FORMAT.format(remindAt)
                        + " 超过 " + Constants.Reminder.EXPIRE_HOURS + " 小时未发出，已作废")
                .dedupKey(dedupKey(row.getId(), remindAt, true))
                // 作废通知写库即已读：列表能翻到，不进未读徽章
                .readAt(now)
                .createdAt(now)
                .build());

        log.info("提醒已作废: taskId={}, userId={}, remindAt={}", row.getId(), row.getUserId(), remindAt);
    }

    private int sendDue(LocalDateTime now) {
        List<Task> rows = taskMapper.selectDueReminders(now, batchSize);
        int done = 0;
        for (Task row : rows) {
            try {
                transactionTemplate.executeWithoutResult(status -> sendOne(row, now));
                done++;
            } catch (RuntimeException e) {
                log.warn("发送提醒失败，跳过: taskId={}, err={}", row.getId(), e.getMessage());
            }
        }
        return done;
    }

    private void sendOne(Task row, LocalDateTime now) {
        int claimed = taskMapper.claimDue(row.getId(), row.getRemindAt(), now);
        if (claimed == 0) {
            // 期间被改时间/完成/转循环，或别的实例抢到了
            return;
        }

        LocalDateTime remindAt = row.getRemindAt();
        notificationMapper.insertIgnore(Notification.builder()
                .userId(row.getUserId())
                .taskId(row.getId())
                .type(Constants.NotificationType.TASK_REMIND)
                .title("任务提醒")
                .content("任务「" + row.getTitle() + "」的提醒时间 "
                        + TIME_FORMAT.format(remindAt) + " 到了")
                .dedupKey(dedupKey(row.getId(), remindAt, false))
                // 正常提醒未读，进徽章
                .readAt(null)
                .createdAt(now)
                .build());

        log.info("提醒已发出: taskId={}, userId={}, remindAt={}", row.getId(), row.getUserId(), remindAt);
    }

    private String dedupKey(Long taskId, LocalDateTime remindAt, boolean missed) {
        long epochSecond = remindAt.atZone(Constants.Period.ZONE).toEpochSecond();
        return missed
                ? "task:" + taskId + ":missed:" + epochSecond
                : "task:" + taskId + ":" + epochSecond;
    }

    /**
     * 一轮扫描的结果
     *
     * @param expired 作废条数
     * @param sent    发出条数
     */
    public record ScanResult(int expired, int sent) {
    }
}
