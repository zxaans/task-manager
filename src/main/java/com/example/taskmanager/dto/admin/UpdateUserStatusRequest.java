package com.example.taskmanager.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 启用 / 禁用账号
 */
@Data
@Schema(description = "修改账号状态")
public class UpdateUserStatusRequest {

    @NotNull(message = "请选择状态")
    @Min(value = 0, message = "状态只能是 0 或 1")
    @Max(value = 1, message = "状态只能是 0 或 1")
    @Schema(description = "0=禁用，1=启用")
    private Integer status;
}
