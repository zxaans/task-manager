package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 登录请求
 *
 * 入参校验在这里做，Controller 加 @Valid 触发，
 * 校验失败由 GlobalExceptionHandler 统一转成 10001。
 */
@Data
@Schema(description = "登录请求")
public class LoginRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(max = 50, message = "用户名长度不能超过 50")
    // 与注册同款白名单。库是 utf8mb4_unicode_ci，'ádmin'、'ß'、全角 'ａdmin'
    // 都能匹配到 admin，但登录限流的 key 只做了大小写折叠，重音/全角变体会绕过
    // 每用户 5 次的上限。在 DTO 层直接拒掉非 ASCII，比在限流层手工模仿 UCA 可靠。
    @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "用户名只能包含字母、数字、下划线")
    @Schema(description = "登录名", example = "admin")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(max = 64, message = "密码长度不能超过 64")
    @Schema(description = "登录密码", example = "Passw0rd!2026")
    private String password;
}
