package com.example.taskmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 系统用户实体
 * 对应数据库表 sys_user
 *
 * 密码只存 BCrypt 哈希；本实体不直接返回给前端，出参统一走 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("sys_user")
public class SysUser {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("username")
    private String username;

    /**
     * BCrypt 密码哈希
     * 敏感字段：禁止写日志、禁止出现在任何响应体里
     */
    @TableField("password_hash")
    private String passwordHash;

    @TableField("nickname")
    private String nickname;

    /**
     * 预设头像标识（whale-1 … whale-6），null 表示前端回退到昵称首字
     * 只存标识不存 URL：图片本体在静态资源里，用户上传是独立的一期
     */
    @TableField("avatar")
    private String avatar;

    /**
     * 状态：0=禁用，1=启用
     * 取值见 Constants.UserStatus
     */
    @TableField("status")
    private Integer status;

    /**
     * 角色：0=普通用户，1=管理员
     * 取值见 Constants.UserRole；管理员由 ADMIN_USERNAME 启动时提升，不自动建号
     */
    @TableField("role")
    private Integer role;

    /**
     * 1=必须先改密码才能用其他接口
     * 管理员重置密码后置位，用户自己改完密码清零
     */
    @TableField("must_change_password")
    private Integer mustChangePassword;

    /**
     * 恢复码的 SHA-256 十六进制；NULL 表示没有可用恢复码
     * 明文只在生成时返回一次，永不落库、永不进日志
     */
    @TableField("recovery_code_hash")
    private String recoveryCodeHash;

    /**
     * token 版本号
     * 每次改密码、主动踢下线时 +1；JWT 里的 ver 和它对不上就说明这张 token 过期了
     */
    @TableField("token_version")
    private Integer tokenVersion;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
