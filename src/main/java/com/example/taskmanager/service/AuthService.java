package com.example.taskmanager.service;

import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.LoginResponse;
import com.example.taskmanager.dto.RegisterRequest;

/**
 * 认证服务接口
 */
public interface AuthService {

    /**
     * 用户名密码登录
     *
     * @param request 登录请求（已通过 @Valid 校验）
     * @return token 与展示信息
     * @throws com.example.taskmanager.exception.BusinessException 用户名或密码错误、账号禁用
     */
    LoginResponse login(LoginRequest request);

    /**
     * 注册并直接登录
     *
     * @param request 注册请求（已通过 @Valid 校验）
     * @return token 与展示信息
     * @throws com.example.taskmanager.exception.BusinessException 用户名已被占用
     */
    LoginResponse register(RegisterRequest request);
}
