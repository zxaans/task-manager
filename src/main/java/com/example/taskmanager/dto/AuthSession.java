package com.example.taskmanager.dto;

/**
 * 认证服务的内部返回体
 *
 * response 会原样返回给客户端；refreshToken 只用来写 HttpOnly Cookie，
 * 绝不能出现在 JSON 响应里，所以控制器要把它拆出来，不能直接序列化本对象。
 */
public record AuthSession(LoginResponse response, String refreshToken) {
}
