package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前登录用户信息
 *
 * 刻意不复用 LoginResponse：这里没有 token，也不该出现 token。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "当前登录用户信息")
public class UserProfileResponse {

    @Schema(description = "用户ID", example = "1")
    private Long id;

    @Schema(description = "登录名", example = "admin")
    private String username;

    @Schema(description = "昵称", example = "管理员")
    private String nickname;

    @Schema(description = "预设头像标识 whale-1 … whale-6，null 表示用昵称首字", example = "whale-1")
    private String avatar;

    @Schema(description = "角色：0=普通用户，1=管理员")
    private Integer role;

    @Schema(description = "true 表示必须先修改密码")
    private Boolean mustChangePassword;
}
