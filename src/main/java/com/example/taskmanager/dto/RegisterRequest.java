package com.example.taskmanager.dto;

import com.example.taskmanager.constant.Constants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注册请求
 *
 * 用户名限定字母、数字、下划线：避免空白和不可见字符混进登录名，
 * 也省得后面做展示时还要转义。
 */
@Data
@Schema(description = "注册请求")
public class RegisterRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 4, max = 50, message = "用户名长度需在 4-50 之间")
    @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "用户名只能包含字母、数字、下划线")
    @Schema(description = "登录名，4-50 位字母数字下划线", example = "zhangsan")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 64, message = "密码长度需在 8-64 之间")
    @Schema(description = "登录密码，8-64 位，需含字母和数字", example = "abc12345")
    private String password;

    /**
     * 昵称：不填就默认用用户名
     *
     * 字符集和「编辑资料」共用同一套白名单，否则注册能塞进来的字符
     * 之后用编辑接口反而改不掉，规则自己打自己。
     * 长度按码点 2-20 在 Service 判：@Size 数的是 UTF-16，emoji 会被算成 2。
     */
    @Pattern(regexp = Constants.Nickname.ALLOWED_PATTERN,
            message = "昵称只能用汉字、字母、数字、下划线或短横线")
    @Schema(description = "昵称，2-20 个字，只能用汉字/字母/数字/下划线/短横线", example = "阿鱼")
    private String nickname;

    /**
     * 邀请码（可选）
     *
     * 服务端配了 auth.register.invite-code 时才校验，没配就不看这个字段。
     * 故意不加 @NotBlank：本地开发不带邀请码也要能注册。
     */
    @Size(max = 64, message = "邀请码过长")
    @Schema(description = "邀请码；服务端开启准入时才需要", example = "tf-2026")
    private String inviteCode;
}
