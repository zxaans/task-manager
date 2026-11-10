package com.example.taskmanager.util;

import com.example.taskmanager.constant.Constants;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * 周期窗口计算
 *
 * 模型：锚点是第一个窗口的第一天，窗口长度固定 n 天，首尾相接铺满时间轴。
 * 完成只往当前窗口盖章，不推进边界，所以没有"下一次到期时间"这种东西。
 *
 * 全部是纯函数（除了 today()），测试里直接传日期，不依赖当前时间。
 */
public final class PeriodCalculator {

    private PeriodCalculator() {
    }

    /**
     * 服务端的"今天"
     *
     * 统一走上海时区，避免部署机器时区不同导致窗口错一天。
     */
    public static LocalDate today() {
        return LocalDate.now(Constants.Period.ZONE);
    }

    /**
     * 计算某天落在哪个窗口
     *
     * @param today        参考日期
     * @param anchor       锚点（首个窗口第一天）
     * @param intervalDays 窗口长度，1-365
     * @return 当前窗口起始日；还没到锚点返回 null
     */
    public static LocalDate periodStart(LocalDate today, LocalDate anchor, int intervalDays) {
        if (today == null || anchor == null) {
            throw new IllegalArgumentException("日期和锚点都不能为空");
        }
        if (intervalDays < Constants.Period.MIN_INTERVAL_DAYS
                || intervalDays > Constants.Period.MAX_INTERVAL_DAYS) {
            throw new IllegalArgumentException("区间天数必须在 1-365 之间: " + intervalDays);
        }
        if (today.isBefore(anchor)) {
            // 周期还没开始：不往前铺窗口，也不允许提前打卡
            return null;
        }
        long days = ChronoUnit.DAYS.between(anchor, today);
        long windows = days / intervalDays;
        return anchor.plusDays(windows * intervalDays);
    }

    /**
     * 当前窗口的右边界（不含）
     *
     * @param periodStart  窗口起始日
     * @param intervalDays 窗口长度
     * @return 下一个窗口的起始日
     */
    public static LocalDate periodEnd(LocalDate periodStart, int intervalDays) {
        return periodStart.plusDays(intervalDays);
    }

    /**
     * 某个日期是不是这个任务网格上的窗口起点
     *
     * 撤销接口用它校验前端/用户传进来的 periodStartDate：
     * 只有网格上的点才可能真的有过记录，其他日期直接按参数错误拒掉。
     */
    public static boolean isOnGrid(LocalDate date, LocalDate anchor, int intervalDays) {
        if (date == null || anchor == null || date.isBefore(anchor)) {
            return false;
        }
        long days = ChronoUnit.DAYS.between(anchor, date);
        return intervalDays > 0 && days % intervalDays == 0;
    }
}
