package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改密码请求
 *
 * 为什么要旧密码：token 可能是别人从浏览器里顺走的，
 * 拿到 token 就能改密码的话，等于把账号直接送人。
 * 校验通过后 token_version +1，其他设备上的旧 token 一起失效。
 */
@Data
@Schema(description = "修改密码请求")
public class ChangePasswordRequest {

    @NotBlank(message = "请输入当前密码")
    @Size(max = 64, message = "密码长度不能超过 64 位")
    @Schema(description = "当前登录密码", example = "Passw0rd!2026")
    private String oldPassword;

    @NotBlank(message = "请输入新密码")
    @Size(min = 8, max = 64, message = "新密码长度需在 8-64 之间")
    @Schema(description = "新密码，8-64 位，需含字母和数字，不能和旧密码相同", example = "Passw0rd!2026")
    private String newPassword;
}
