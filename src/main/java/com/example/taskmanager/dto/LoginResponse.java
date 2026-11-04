package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 登录响应
 *
 * 只返回 token 和展示用信息，绝不包含密码哈希。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "登录响应")
public class LoginResponse {

    @Schema(description = "JWT，调用受保护接口时放在请求头 Authorization: Bearer <token>")
    private String token;

    @Schema(description = "token 类型，固定 Bearer")
    private String tokenType;

    @Schema(description = "有效期（秒）")
    private long expiresIn;

    @Schema(description = "登录名")
    private String username;

    @Schema(description = "昵称")
    private String nickname;
}
