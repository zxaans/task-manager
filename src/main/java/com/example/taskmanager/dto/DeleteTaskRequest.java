package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 删除任务请求
 *
 * 只有删除「高优先级」的任务时才需要密码：
 * 高优先级记录的是对外承诺的留痕，删掉之后补不回来；
 * 低/中优先级再建一条就行，不值得每次都让人输密码。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "删除任务请求，仅删除高优先级任务时需要密码")
public class DeleteTaskRequest {

    @Schema(description = "当前账号的登录密码，删除高优先级任务时必填", example = "Passw0rd!2026")
    @Size(max = 64, message = "密码长度不能超过 64 位")
    private String password;
}
