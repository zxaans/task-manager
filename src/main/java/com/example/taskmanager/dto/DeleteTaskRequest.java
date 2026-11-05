package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 删除任务请求
 *
 * 只有删除「已完成」的任务时才需要密码：
 * 已完成记录删掉之后没有地方能找回，误点一次的代价最高，
 * 待办和进行中再建一条就行，不值得每次都让人输密码。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "删除任务请求，仅删除已完成任务时需要密码")
public class DeleteTaskRequest {

    @Schema(description = "当前账号的登录密码，删除已完成任务时必填", example = "admin123")
    @Size(max = 64, message = "密码长度不能超过 64 位")
    private String password;
}
