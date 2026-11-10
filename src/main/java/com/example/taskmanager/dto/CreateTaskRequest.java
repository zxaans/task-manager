package com.example.taskmanager.dto;

import com.example.taskmanager.constant.Constants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 创建任务请求
 *
 * 故意不接收 status：新任务一律从"待办"开始，想标完成必须走状态流转，
 * 否则客户端可以直接建一条已完成任务，绕过 待办 -> 进行中 -> 已完成 的规则。
 */
@Data
public class CreateTaskRequest {

    @NotBlank(message = "任务标题不能为空")
    @Size(max = 100, message = "任务标题长度不能超过100字符")
    private String title;

    @Size(max = 500, message = "任务描述长度不能超过500字符")
    private String description;

    @Min(value = 0, message = "优先级必须在 0-2 之间")
    @Max(value = 2, message = "优先级必须在 0-2 之间")
    private Integer priority;

    /**
     * 周期窗口天数：不给就是一次性任务；给了必须带锚点
     */
    @Min(value = 1, message = "区间天数必须在 1-365 之间")
    @Max(value = 365, message = "区间天数必须在 1-365 之间")
    @Schema(description = "周期窗口天数，1=每天 7=每周，不传=一次性任务", example = "7")
    private Integer repeatIntervalDays;

    @Schema(description = "周期起始日（首个窗口第一天），和 repeatIntervalDays 必须同时出现", example = "2026-11-02")
    private LocalDate repeatAnchorDate;

    /**
     * 提醒时间：第一版只支持一次性任务，和周期字段同时出现直接 10001
     */
    @Schema(description = "提醒时间，ISO-8601 本地时间；只有一次性任务能设", example = "2026-11-12T09:00:00")
    private LocalDateTime remindAt;

    /**
     * 循环任务提前提醒：在下次重置前多少分钟提醒，和周期字段同时出现才有效
     */
    @Min(value = 1, message = "提前提醒必须在 1 分钟以上")
    @Max(value = Constants.Reminder.MAX_BEFORE_MINUTES, message = "提前提醒不能超过 7 天")
    @Schema(description = "循环任务提前提醒的分钟数，1-10080；一次性任务请用 remindAt", example = "1440")
    private Integer remindBeforeMinutes;
}
