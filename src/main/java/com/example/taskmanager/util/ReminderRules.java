package com.example.taskmanager.util;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.exception.BusinessException;

import java.time.LocalDateTime;

/**
 * 提醒参数的统一校验规则。
 *
 * 为什么单独抽出来：创建和编辑各写一套同样的判断，规则一改就得改两处，
 * 而且两处的文案容易漂移。这里只放不依赖状态、不查库的纯规则，
 * 「按最终态判断」这种需要上下文的逻辑仍留在 Service 里组合调用。
 */
public final class ReminderRules {

    private ReminderRules() {
    }

    /**
     * 两个提醒字段是两套模型：绝对时间给一次性任务，提前量给循环任务，
     * 同一个请求同时给，分不清用户想用哪个。
     */
    public static void checkFieldsExclusive(LocalDateTime remindAt, Integer remindBeforeMinutes) {
        if (remindAt != null && remindBeforeMinutes != null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "提醒时间和提前提醒不能同时设置");
        }
    }

    /**
     * 绝对提醒的适用对象：循环任务的时间每天都不一样，绝对时间没有意义；
     * 已完成的任务也不需要再提醒。
     */
    public static void checkAbsoluteTarget(boolean repeat, boolean done) {
        if (repeat) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "循环任务请设置提前提醒，不要用绝对提醒时间");
        }
        if (done) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "已完成的任务不能设置提醒");
        }
    }

    /**
     * 绝对提醒的时刻必须晚于当前。
     *
     * 编辑场景只在时间真的变了时才调这里：与旧值相同要原样保留，
     * 否则改个标题也会被已经过期的回显值卡死。
     */
    public static void checkAbsoluteTime(LocalDateTime remindAt, LocalDateTime now) {
        if (!remindAt.isAfter(now)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "提醒时间必须晚于当前时刻");
        }
    }

    /**
     * 提前提醒只适用于循环任务：一次性任务没有「下一个窗口」，提前多久都不成立。
     */
    public static void checkBeforeTarget(boolean repeat) {
        if (!repeat) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "一次性任务请设置具体的提醒时间，不要用提前提醒");
        }
    }

    /**
     * 提前量的取值：绝对上限 7 天，同时不能超过任务自己的周期长度。
     * 每日任务配「提前 2 天」会让提醒点落进上一个窗口，退化成窗口一开就响。
     */
    public static void checkBeforeRange(Integer minutes, Integer intervalDays) {
        if (minutes == null || minutes < 1 || minutes > Constants.Reminder.MAX_BEFORE_MINUTES) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "提前提醒必须在 1 分钟到 7 天之间");
        }
        int maxForTask = intervalDays == null ? 0 : intervalDays * Constants.Reminder.MINUTES_PER_DAY;
        if (minutes > maxForTask) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "提前提醒不能超过周期长度（" + intervalDays + " 天）");
        }
    }
}
