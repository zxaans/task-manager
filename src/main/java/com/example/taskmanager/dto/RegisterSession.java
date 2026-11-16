package com.example.taskmanager.dto;

/**
 * 注册结果
 *
 * 恢复码只在注册成功这一刻返回一次，之后库里只剩哈希。
 * 单独包一层而不是塞进 LoginResponse：登录、刷新不应该出现 recoveryCode 字段。
 */
public record RegisterSession(AuthSession session, String recoveryCode) {
}
