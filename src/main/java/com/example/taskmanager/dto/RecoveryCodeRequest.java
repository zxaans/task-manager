package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 重新生成恢复码
 *
 * 要验当前密码：这是「把一张能重置密码的码交出去」，不能只凭一个登录态。
 * 接口只生成新码，永远不会返回库里已有的旧码。
 */
@Data
@Schema(description = "重新生成恢复码")
public class RecoveryCodeRequest {

    @NotBlank(message = "请输入登录密码")
    @Schema(description = "当前登录密码")
    private String password;
}
