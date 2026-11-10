package com.example.taskmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 站内通知实体
 *
 * 没有外键：任务删掉后通知保留快照语义，用户点进去看到"任务已删除"；
 * 账号删除时由应用显式清空。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("notification")
public class Notification {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    /** 关联任务；任务删除后仍保留这个 ID 用于展示，不做联动 */
    @TableField("task_id")
    private Long taskId;

    /** TASK_REMIND / TASK_REMIND_MISSED，见 Constants.NotificationType */
    @TableField("type")
    private String type;

    @TableField("title")
    private String title;

    @TableField("content")
    private String content;

    /** 去重键：同一任务的同一提醒时刻只会产生一条 */
    @TableField("dedup_key")
    private String dedupKey;

    /** 已读时刻；null 表示未读 */
    @TableField("read_at")
    private LocalDateTime readAt;

    /** 创建时刻，应用显式传入，不依赖数据库默认值 */
    @TableField("created_at")
    private LocalDateTime createdAt;
}
