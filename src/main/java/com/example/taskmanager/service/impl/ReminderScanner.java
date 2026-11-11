package com.example.taskmanager.service.impl;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.Notification;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.mapper.NotificationMapper;
import com.example.taskmanager.mapper.TaskCompletionMapper;
import com.example.taskmanager.mapper.TaskMapper;
import com.example.taskmanager.service.PushNotifier;
import com.example.taskmanager.util.PeriodCalculator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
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
    private final TaskCompletionMapper taskCompletionMapper;
    private final NotificationMapper notificationMapper;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final PushNotifier pushNotifier;
    private final int batchSize;

    public ReminderScanner(TaskMapper taskMapper,
                           TaskCompletionMapper taskCompletionMapper,
                           NotificationMapper notificationMapper,
                           Clock clock,
                           PlatformTransactionManager transactionManager,
                           PushNotifier pushNotifier,
                           @Value("${task.reminder.batch-size:100}") int batchSize) {
        this.taskMapper = taskMapper;
        this.taskCompletionMapper = taskCompletionMapper;
        this.notificationMapper = notificationMapper;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.pushNotifier = pushNotifier;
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
        int repeatSent = sendRepeatDue(now);
        pushDigest(sent + repeatSent);
        return new ScanResult(expired, sent, repeatSent);
    }

    /**
     * 本轮有新提醒就推一条聚合消息
     *
     * 不逐条推：免费通道有每日额度，逐条推既刷屏又烧额度。内容只写条数，
     * 不带任务正文——它要过第三方。推送失败只记日志，站内通知已经落库。
     */
    private void pushDigest(int count) {
        if (count <= 0) {
            return;
        }
        try {
            pushNotifier.send("你有 " + count + " 条任务提醒，打开 TaskFlow 查看");
        } catch (RuntimeException e) {
            log.warn("外部推送失败，站内通知不受影响: {}", e.getMessage());
        }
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

    /**
     * 第三趟：循环任务的提前提醒
     *
     * 窗口是滚动的，提醒点必须现算，所以整批捞出来在 Java 里判断；
     * 单个任务只是「有没有设置提前量」，量不大。
     */
    private int sendRepeatDue(LocalDateTime now) {
        List<Task> rows = taskMapper.selectRepeatReminders();
        int done = 0;
        for (Task row : rows) {
            try {
                Boolean sent = transactionTemplate.execute(status -> sendRepeatOne(row, now));
                if (Boolean.TRUE.equals(sent)) {
                    done++;
                }
            } catch (RuntimeException e) {
                log.warn("循环提醒失败，跳过: taskId={}, err={}", row.getId(), e.getMessage());
            }
        }
        return done;
    }

    /**
     * @return true 表示这次真的写了一条通知
     */
    private boolean sendRepeatOne(Task row, LocalDateTime now) {
        int interval = row.getRepeatIntervalDays();
        LocalDate today = LocalDate.now(clock);
        LocalDate periodStart = PeriodCalculator.periodStart(today, row.getRepeatAnchorDate(), interval);
        if (periodStart == null) {
            // 周期还没开始，没有提醒点
            return false;
        }

        LocalDateTime nextReset = PeriodCalculator.periodEnd(periodStart, interval).atStartOfDay();
        LocalDateTime remindPoint = nextReset.minusMinutes(row.getRemindBeforeMinutes());
        if (now.isBefore(remindPoint)) {
            return false;
        }

        // 本期已完成就不打扰；窗口没结束时提醒点已过也照发，迟到比没有强
        if (taskCompletionMapper.countByTaskAndPeriod(row.getId(), row.getUserId(), periodStart) > 0) {
            return false;
        }

        // 同一个窗口只发一次：先查再插，别每轮扫描都去撞一次唯一键
        String dedup = "task:" + row.getId() + ":period:" + periodStart + ":before";
        if (notificationMapper.countByDedup(row.getUserId(), dedup) > 0) {
            return false;
        }

        notificationMapper.insertIgnore(Notification.builder()
                .userId(row.getUserId())
                .taskId(row.getId())
                .type(Constants.NotificationType.TASK_REMIND)
                .title("任务提醒")
                .content("任务「" + row.getTitle() + "」本期还有 "
                        + formatLeft(nextReset, now) + " 到期，别忘了做")
                .dedupKey(dedup)
                .readAt(null)
                .createdAt(now)
                .build());

        log.info("循环提醒已发出: taskId={}, userId={}, 窗口={}",
                row.getId(), row.getUserId(), periodStart);
        return true;
    }

    /**
     * 剩余时间分档：≥48 小时说天，≥1 小时说小时，其余说分钟
     */
    private String formatLeft(LocalDateTime nextReset, LocalDateTime now) {
        long minutes = Duration.between(now, nextReset).toMinutes();
        if (minutes < 0) {
            minutes = 0;
        }
        if (minutes >= 48 * 60) {
            return (minutes / (24 * 60)) + " 天";
        }
        if (minutes >= 60) {
            return (minutes / 60) + " 小时";
        }
        return minutes + " 分钟";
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
     * @param expired    作废条数
     * @param sent       一次性提醒发出条数
     * @param repeatSent 循环提醒发出条数
     */
    public record ScanResult(int expired, int sent, int repeatSent) {
    }
}
