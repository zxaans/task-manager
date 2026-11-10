package com.example.taskmanager.dto;

import com.example.taskmanager.entity.Notification;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通知出参
 *
 * 只给前端要用的字段：userId、dedupKey 这类内部标识不出去。
 */
@Data
@Builder
public class NotificationView {

    private Long id;

    private Long taskId;

    private String type;

    private String title;

    private String content;

    private LocalDateTime readAt;

    private LocalDateTime createdAt;

    public static NotificationView of(Notification n) {
        return NotificationView.builder()
                .id(n.getId())
                .taskId(n.getTaskId())
                .type(n.getType())
                .title(n.getTitle())
                .content(n.getContent())
                .readAt(n.getReadAt())
                .createdAt(n.getCreatedAt())
                .build();
    }
}
