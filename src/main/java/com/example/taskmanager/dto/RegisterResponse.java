package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/**
 * 注册响应
 *
 * 在登录响应基础上多一个 recoveryCode，只在这里出现一次：
 * 库里只存哈希，之后任何接口都拿不回这张码。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "注册响应")
public class RegisterResponse extends LoginResponse {

    @Schema(description = "一次性恢复码，只显示这一次；丢了只能找管理员重置")
    private String recoveryCode;
}
