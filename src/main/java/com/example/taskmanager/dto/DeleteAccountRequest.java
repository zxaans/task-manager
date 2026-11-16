package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注销账号请求
 *
 * 不可逆操作，两道锁：密码证明是本人，手打用户名证明不是手滑点错。
 * 用户名叫用户照着屏幕敲，比"确定/取消"那种弹窗难误触得多。
 */
@Data
@Schema(description = "注销账号请求")
public class DeleteAccountRequest {

    @NotBlank(message = "请输入登录密码")
    @Size(max = 64, message = "密码长度不能超过 64 位")
    @Schema(description = "当前登录密码", example = "Passw0rd!2026")
    private String password;

    @NotBlank(message = "请输入用户名以确认注销")
    @Size(max = 50, message = "用户名长度不能超过 50")
    @Schema(description = "手动输入当前用户名，必须完全一致，防止误删", example = "admin")
    private String username;
}
