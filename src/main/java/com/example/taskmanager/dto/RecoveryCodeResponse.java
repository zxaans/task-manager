package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 新生成的恢复码
 *
 * 只出现这一次，前后端都不该缓存它。
 */
@Schema(description = "恢复码响应")
public record RecoveryCodeResponse(
        @Schema(description = "一次性恢复码，只显示这一次") String recoveryCode) {
}
