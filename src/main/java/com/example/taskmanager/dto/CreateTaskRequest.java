package com.example.taskmanager.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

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
}
