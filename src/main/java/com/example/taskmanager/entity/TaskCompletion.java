package com.example.taskmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 周期任务完成记录
 * 对应数据库表 task_completion
 *
 * 一个任务每个窗口最多一条，(task_id, period_start_date) 唯一。
 * 循环任务的 task.status 只存 0/1，"本期完成了没"靠这张表判断，
 * 所以历史打卡不会被下一期覆盖。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("task_completion")
public class TaskCompletion {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("task_id")
    private Long taskId;

    /**
     * 归属用户：从 task.user_id 复制，查询列表时省一次回表
     */
    @TableField("user_id")
    private Long userId;

    @TableField("period_start_date")
    private LocalDate periodStartDate;

    @TableField("completed_at")
    private LocalDateTime completedAt;
}
