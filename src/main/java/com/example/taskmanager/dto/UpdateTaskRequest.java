package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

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
}
