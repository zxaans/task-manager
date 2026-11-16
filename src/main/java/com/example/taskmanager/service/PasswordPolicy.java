package com.example.taskmanager.service;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * 密码强度策略。
 *
 * 只校验"新设置的密码"（注册、改密码），登录不校验——老账号的密码可能不满足新规则，
 * 在登录口拦人等于把老用户锁在门外。
 *
 * 规则：8-64 位，至少一个字母和一个数字，拒绝常见弱口令。
 * 复杂度不追求花哨，目的是让撞库的成本高于收益。
 */
@Component
public class PasswordPolicy {

    private static final int MIN_LENGTH = 8;
    private static final int MAX_LENGTH = 64;

    /** 常见弱口令，命中直接拒绝；比较时统一小写 */
    private static final Set<String> WEAK_PASSWORDS = Set.of(
            "12345678", "123456789", "1234567890",
            "password", "password1", "passw0rd",
            "qwerty123", "11111111", "00000000",
            "admin123", "letmein1", "iloveyou",
            "woaini1314", "a1234567");

    public void validate(String password) {
        if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "密码长度必须在 " + MIN_LENGTH + "-" + MAX_LENGTH + " 位之间");
        }
        // 与前端校验保持一致：只认 ASCII 字母和数字
        boolean hasLetter = password.chars()
                .anyMatch(c -> (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'));
        boolean hasDigit = password.chars().anyMatch(c -> c >= '0' && c <= '9');
        if (!hasLetter || !hasDigit) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "密码必须同时包含字母和数字");
        }
        if (WEAK_PASSWORDS.contains(password.toLowerCase(Locale.ROOT))) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "密码过于常见，请换一个");
        }
    }
}
