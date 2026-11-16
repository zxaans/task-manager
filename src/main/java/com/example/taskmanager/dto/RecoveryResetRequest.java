package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 用恢复码重置密码
 *
 * 用户名的字符集与登录/注册保持一致：这一层挡住的输入不会进限流，
 * 所以限流 key 不需要模仿完整的 UCA 权重。
 */
@Data
@Schema(description = "恢复码重置密码")
public class RecoveryResetRequest {

    @NotBlank(message = "请输入用户名")
    @Pattern(regexp = "^[A-Za-z0-9_]{4,50}$", message = "用户名格式不正确")
    @Schema(description = "登录名")
    private String username;

    /** 大小写、连字符由服务端归一化，这里只限长度 */
    @NotBlank(message = "请输入恢复码")
    @Size(max = 64, message = "恢复码格式不正确")
    @Schema(description = "一次性恢复码，形如 XXXXX-XXXXX-XXXXX-XXXXX")
    private String recoveryCode;

    /** 强度由 PasswordPolicy 统一校验，这里只防空 */
    @NotBlank(message = "请输入新密码")
    @Schema(description = "新密码，8-64 位且含字母和数字")
    private String newPassword;
}
