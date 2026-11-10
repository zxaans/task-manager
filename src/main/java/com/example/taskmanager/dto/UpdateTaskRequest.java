package com.example.taskmanager.dto;

import com.example.taskmanager.constant.Constants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 更新任务请求
 *
 * 字段都可为 null，null 表示"这次不改这个字段"（Mapper 动态 SQL 只更新非空列）。
 * 传了就必须合法：标题不能是空串（@Size(min = 1)），纯空格由 Service 兜底。
 */
@Data
public class UpdateTaskRequest {

    @Size(min = 1, max = 100, message = "任务标题长度必须在1-100字符之间")
    private String title;

    @Size(max = 500, message = "任务描述长度不能超过500字符")
    private String description;

    @Min(value = 0, message = "任务状态必须是 0-2")
    @Max(value = 2, message = "任务状态必须是 0-2")
    private Integer status;

    @Min(value = 0, message = "优先级必须在 0-2 之间")
    @Max(value = 2, message = "优先级必须在 0-2 之间")
    private Integer priority;

    /**
     * 高优先级降成低/中时要带登录密码（跟删除高优先级任务同一把锁）。
     * 其他情况传了也不会被读取。
     */
    @Size(max = 64, message = "密码长度不能超过 64 位")
    @Schema(description = "登录密码，仅在高优先级降级时必填")
    private String password;

    /**
     * 周期窗口天数：和 repeatAnchorDate 必须成对出现，
     * 只给一个分不清是想改长度还是想改起点，一律 10001
     */
    @Min(value = 1, message = "区间天数必须在 1-365 之间")
    @Max(value = 365, message = "区间天数必须在 1-365 之间")
    @Schema(description = "周期窗口天数，1=每天 7=每周；要与 repeatAnchorDate 一起传", example = "7")
    private Integer repeatIntervalDays;

    @Schema(description = "周期起始日，和 repeatIntervalDays 必须成对出现", example = "2026-11-02")
    private LocalDate repeatAnchorDate;

    /**
     * 关闭循环。和两个周期字段互斥：一个说关、一个说要设，没法同时满足
     */
    @Schema(description = "是否关闭循环；true 表示变回一次性任务，false 等于没传", example = "false")
    private Boolean clearRepeat;

    /**
     * 提醒时间：和 clearRemindAt 互斥；与旧值相同则原样保留，哪怕是过去的时间
     */
    @Schema(description = "提醒时间，ISO-8601 本地时间；与库中旧值相同则不校验是否已过期", example = "2026-11-12T09:00:00")
    private LocalDateTime remindAt;

    /**
     * 清空提醒。和 remindAt 互斥
     */
    @Schema(description = "是否清空提醒；true 表示不再提醒，false 等于没传", example = "false")
    private Boolean clearRemindAt;

    /**
     * 循环任务提前提醒：在下次重置前多少分钟提醒
     */
    @Min(value = 1, message = "提前提醒必须在 1 分钟以上")
    @Max(value = Constants.Reminder.MAX_BEFORE_MINUTES, message = "提前提醒不能超过 7 天")
    @Schema(description = "循环任务提前提醒的分钟数，1-10080；一次性任务请用 remindAt", example = "1440")
    private Integer remindBeforeMinutes;

    /**
     * 清空循环任务的提前提醒。和 remindBeforeMinutes 互斥
     */
    @Schema(description = "是否清空循环提前提醒；true 表示不再提醒，false 等于没传", example = "false")
    private Boolean clearRemindBefore;
}
