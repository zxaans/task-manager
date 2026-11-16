package com.example.taskmanager.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理后台的用户列表项
 *
 * 刻意不含 passwordHash / recoveryCodeHash，也不含任务内容：
 * 后台只给账号元数据和任务数量，隐私边界画在这里。
 */
@Data
@Builder
@Schema(description = "管理后台用户列表项")
public class AdminUserView {

    private Long id;
    private String username;
    private String nickname;

    @Schema(description = "角色：0=普通用户，1=管理员")
    private Integer role;

    @Schema(description = "状态：0=禁用，1=启用")
    private Integer status;

    @Schema(description = "true 表示必须先改密码")
    private Integer mustChangePassword;

    @Schema(description = "名下任务数量，零任务显示 0")
    private Long taskCount;

    private LocalDateTime createTime;
}
