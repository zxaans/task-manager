package com.example.taskmanager.dto;

import com.example.taskmanager.constant.Constants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 编辑资料请求
 *
 * 部分更新语义：字段为 null 就不动（不是清空）。
 * 字符集不管空串也一律按白名单过一遍，省得「昵称=空串」被当成"没改"混过去。
 */
@Data
@Schema(description = "编辑资料请求，字段为 null 表示这次不改")
public class UpdateProfileRequest {

    /**
     * 长度按码点算（2-20），交给 Service 判：Bean Validation 的 @Size 数的是
     * UTF-16 长度，emoji 会被算成 2 个字，规则写在 DTO 里迟早会歪。
     */
    @Pattern(regexp = Constants.Nickname.ALLOWED_PATTERN,
            message = "昵称只能用汉字、字母、数字、下划线或短横线")
    @Schema(description = "昵称，2-20 个字，只能用汉字/字母/数字/下划线/短横线", example = "阿鱼")
    private String nickname;

    @Size(max = 32, message = "头像标识不合法")
    @Schema(description = "预设头像标识 whale-1 … whale-6，不传表示不改", example = "whale-1")
    private String avatar;

    /**
     * 清空头像，回到"用昵称首字"。
     * 和 avatar 互斥：一个说换成哪个、一个说清空，同时出现分不清用户想干什么。
     */
    @Schema(description = "是否清空头像；true 表示回到昵称首字，false 等于没传", example = "false")
    private Boolean clearAvatar;
}
