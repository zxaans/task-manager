package com.example.taskmanager.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 管理员重置恢复码的结果
 *
 * 与用户自己重新生成的语义相同：旧码立即作废，新码只显示这一次。
 */
@Schema(description = "重置恢复码结果")
public record ResetRecoveryCodeResponse(
        @Schema(description = "被重置的用户名") String username,
        @Schema(description = "新恢复码，只显示这一次") String recoveryCode) {
}
