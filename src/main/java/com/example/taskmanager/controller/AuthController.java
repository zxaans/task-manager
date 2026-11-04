package com.example.taskmanager.controller;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.LoginResponse;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.dto.UserProfileResponse;
import com.example.taskmanager.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证控制器
 *
 * 完整路径带 context-path：POST /api/auth/login
 */
@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "认证", description = "登录、注册、当前用户与注销")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    @Operation(summary = "登录", description = "校验用户名密码，成功返回 JWT")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.success(authService.login(request));
    }

    @PostMapping("/register")
    @Operation(summary = "注册", description = "创建账号并直接返回 JWT，用户名唯一")
    public Result<LoginResponse> register(@Valid @RequestBody RegisterRequest request) {
        return Result.success(authService.register(request));
    }

    @GetMapping("/me")
    @Operation(summary = "当前用户", description = "返回 token 对应的用户资料，前端用来刷新右上角信息")
    public Result<UserProfileResponse> me(@RequestAttribute("userId") Long userId) {
        return Result.success(authService.getProfile(userId));
    }

    @PostMapping("/logout")
    @Operation(summary = "注销", description = "把当前 token 的 jti 写入 Redis 黑名单，立即失效")
    public Result<Void> logout(
            // 旧版本 token 没有 jti，这里允许为空：注销请求本身仍返回成功，但只能等它自然过期
            @RequestAttribute(value = "jti", required = false) String jti,
            @RequestAttribute(value = "tokenRemainingSeconds", required = false) Long ttlSeconds) {
        authService.logout(jti, ttlSeconds == null ? 0 : ttlSeconds);
        return Result.success();
    }
}
