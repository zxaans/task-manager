package com.example.taskmanager.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 任务统计
 *
 * 口径与列表分桶完全一致：列表里「已完成」有几条，这里的 doneTotal 就是几条。
 * 一次性与循环分别计数，前端用在已完成卡的扇形图里。
 */
@Data
@Builder
public class TaskStatistics {

    /** 待办数（分桶后） */
    private int todo;

    /** 进行中数（分桶后） */
    private int doing;

    /** 已完成总数 = 一次性已完成 + 循环本期已完成 */
    private int doneTotal;

    /** 一次性已完成，扇形图第一段 */
    private int oneOffDone;

    /** 循环本期已完成，扇形图第二段 */
    private int repeatDoneThisPeriod;

    /** 完成率 = doneTotal / (todo + doing + doneTotal)，0-1 */
    private double completionRate;

    /**
     * 跨零点心跳：所有循环任务里最早的下一个窗口起点
     *
     * 没有循环任务、或没有未来窗口时为 null，前端跳过对比。
     * 注意它和 TaskView.nextResetAt 同名字不同义：后者是单任务派生字段，
     * 未开始时为 null；这里聚合时要改用未开始任务的 startsAt。
     */
    private LocalDateTime nextResetAt;
}
