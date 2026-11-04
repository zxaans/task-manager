package com.example.taskmanager.service.impl;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.LoginResponse;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.mapper.SysUserMapper;
import com.example.taskmanager.service.AuthService;
import com.example.taskmanager.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 认证服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthServiceImpl implements AuthService {

    /**
     * 用户不存在时用来陪跑一次 BCrypt 校验的占位哈希。
     * 目的：让"用户不存在"和"密码错误"的响应耗时接近，避免通过时间差猜用户名。
     * 这个哈希对应的明文不使用，也不在任何地方出现。
     */
    private static final String DUMMY_HASH =
            "$2b$10$On5JyJId5JNCEPOnCyiK..v.VCbnZm.2k1KdYwXqudyXqw.8mmZVa";

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    @Override
    public LoginResponse login(LoginRequest request) {
        SysUser user = sysUserMapper.selectByUsername(request.getUsername());

        // 统一提示"用户名或密码错误"：区分两者等于免费给攻击者做用户名枚举
        if (user == null) {
            passwordEncoder.matches(request.getPassword(), DUMMY_HASH);
            log.warn("登录失败，用户不存在: username={}", request.getUsername());
            throw new BusinessException(Constants.ErrorCode.LOGIN_FAILED, "用户名或密码错误");
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            log.warn("登录失败，密码错误: userId={}", user.getId());
            throw new BusinessException(Constants.ErrorCode.LOGIN_FAILED, "用户名或密码错误");
        }

        if (!Integer.valueOf(Constants.UserStatus.ENABLED).equals(user.getStatus())) {
            log.warn("登录失败，账号已禁用: userId={}", user.getId());
            throw new BusinessException(Constants.ErrorCode.UNAUTHORIZED, "账号已被禁用");
        }

        String token = jwtUtil.generateToken(user);
        // 敏感字段不外泄：这里只打 ID 和用户名，密码哈希不进日志
        log.info("登录成功: userId={}, username={}", user.getId(), user.getUsername());

        return LoginResponse.builder()
                .token(token)
                .tokenType("Bearer")
                .expiresIn(jwtUtil.getExpirationSeconds())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .build();
    }
}
