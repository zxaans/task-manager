package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/**
 * 登录响应
 *
 * 只返回 token 和展示用信息，绝不包含密码哈希。
 * role 与 mustChangePassword 让前端决定要不要显示管理入口、要不要强制弹改密框；
 * 真正的权限判断在服务端，不依赖这两个字段。
 */
@Data
@SuperBuilder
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

    @Schema(description = "角色：0=普通用户，1=管理员")
    private Integer role;

    @Schema(description = "true 表示必须先修改密码才能使用其他接口")
    private Boolean mustChangePassword;
}
