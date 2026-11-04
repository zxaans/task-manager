package com.example.taskmanager.service.impl;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.LoginResponse;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.dto.UserProfileResponse;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.mapper.SysUserMapper;
import com.example.taskmanager.service.AuthService;
import com.example.taskmanager.service.TokenBlacklistService;
import com.example.taskmanager.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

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
    private final TokenBlacklistService tokenBlacklistService;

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

        // 敏感字段不外泄：这里只打 ID 和用户名，密码哈希不进日志
        log.info("登录成功: userId={}, username={}", user.getId(), user.getUsername());

        return buildLoginResponse(user);
    }

    @Override
    @Transactional
    public LoginResponse register(RegisterRequest request) {
        String username = request.getUsername().trim();

        // 先查一次是为了给出友好提示；并发注册时下面 catch 唯一索引冲突才是最终防线
        if (sysUserMapper.selectByUsername(username) != null) {
            throw new BusinessException(Constants.ErrorCode.USERNAME_TAKEN, "用户名已被占用");
        }

        SysUser user = SysUser.builder()
                .username(username)
                // 只存哈希，BCrypt 自带随机盐；日志和响应里都不出现明文
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .nickname(StringUtils.hasText(request.getNickname()) ? request.getNickname().trim() : username)
                .status(Constants.UserStatus.ENABLED)
                .build();

        try {
            sysUserMapper.insert(user);
        } catch (DuplicateKeyException e) {
            // 两个请求同时通过上面的查询时，靠 uk_username 兜底
            log.warn("注册撞唯一索引: username={}", username);
            throw new BusinessException(Constants.ErrorCode.USERNAME_TAKEN, "用户名已被占用");
        }

        log.info("注册成功: userId={}, username={}", user.getId(), user.getUsername());
        return buildLoginResponse(user);
    }

    @Override
    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            // token 签名有效但用户已被删除：按未授权处理，不泄露"这个 ID 曾经存在"
            throw new BusinessException(Constants.ErrorCode.UNAUTHORIZED, "用户不存在或已被删除");
        }
        return UserProfileResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public void logout(String jti, long ttlSeconds) {
        // 旧版本签发的 token 可能没有 jti；这类 token 只能等它自然过期。
        // 现在签发的 token 都带 jti，注销后立即失效。
        if (jti == null || jti.isBlank()) {
            log.warn("注销时 token 缺少 jti，只能等待自然过期");
            return;
        }
        tokenBlacklistService.revoke(jti, ttlSeconds);
        log.info("用户注销成功: jti={}", jti);
    }

    /**
     * 登录与注册共用的响应组装
     * 用户实体只在这里转成 DTO，passwordHash 不会离开 Service
     */
    private LoginResponse buildLoginResponse(SysUser user) {
        return LoginResponse.builder()
                .token(jwtUtil.generateToken(user))
                .tokenType("Bearer")
                .expiresIn(jwtUtil.getExpirationSeconds())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .build();
    }
}
