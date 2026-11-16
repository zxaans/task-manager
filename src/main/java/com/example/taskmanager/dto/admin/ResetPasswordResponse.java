package com.example.taskmanager.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 管理员重置密码的结果
 *
 * 临时密码只出现这一次：管理员念给用户，用户登录后被强制改密。
 * 日志、缓存、响应头都不能留它。
 */
@Schema(description = "重置密码结果")
public record ResetPasswordResponse(
        @Schema(description = "被重置的用户名") String username,
        @Schema(description = "一次性临时密码，用户登录后必须修改") String tempPassword) {
}
