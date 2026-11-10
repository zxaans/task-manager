package com.example.taskmanager.service;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 二次密码校验
 *
 * 抽成独立组件而不是塞进某个 Service：
 * 删任务要用，改密码、删账号也要用，谁需要谁注入，不用互相依赖。
 *
 * 失败要计数：这一步的正经威胁模型是「token 已经被顺走」，
 * 光有 token 就能无限次试密码，BCrypt 再慢也架不住慢慢磨。
 * 五次锁十五分钟，和登录限流一个量级，但计数分开存。
 *
 * 注意日志只打 userId，密码原文一个字都不能进日志。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserPasswordVerifier {

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final PasswordVerifyLimiter passwordVerifyLimiter;

    /**
     * 校验当前登录用户的密码
     *
     * @param userId      当前登录用户ID
     * @param rawPassword 用户输入的明文密码
     * @throws BusinessException 未输入、已锁定、用户不存在或密码不匹配
     */
    public void verify(Long userId, String rawPassword) {
        if (!StringUtils.hasText(rawPassword)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "请输入登录密码");
        }

        // 锁定检查放在 BCrypt 之前：已经试错太多次就不该再让人消耗 CPU
        if (passwordVerifyLimiter.isBlocked(userId)) {
            log.warn("二次验密被限流: userId={}", userId);
            throw new BusinessException(Constants.ErrorCode.LOGIN_RATE_LIMITED,
                    "密码错误次数过多，请稍后再试");
        }

        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            // token 有效但用户被删了，按未授权处理，跟 /auth/me 保持一致
            throw new BusinessException(Constants.ErrorCode.UNAUTHORIZED, "用户不存在或已被删除");
        }

        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            passwordVerifyLimiter.recordFailure(userId);
            log.warn("密码校验失败: userId={}", userId);
            throw new BusinessException(Constants.ErrorCode.PASSWORD_WRONG, "密码不正确");
        }

        // 成功一次就清零，别让历史失败拖累正常操作
        passwordVerifyLimiter.clear(userId);
    }
}
