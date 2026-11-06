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
     * 状态：0=禁用，1=启用
     * 取值见 Constants.UserStatus
     */
    @TableField("status")
    private Integer status;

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
