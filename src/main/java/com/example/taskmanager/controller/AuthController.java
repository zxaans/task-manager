package com.example.taskmanager.controller;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.component.RefreshTokenCookie;
import com.example.taskmanager.dto.AuthSession;
import com.example.taskmanager.dto.ChangePasswordRequest;
import com.example.taskmanager.dto.DeleteAccountRequest;
import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.LoginResponse;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.dto.RegisterResponse;
import com.example.taskmanager.dto.RegisterSession;
import com.example.taskmanager.dto.UpdateProfileRequest;
import com.example.taskmanager.dto.UserProfileResponse;
import com.example.taskmanager.exception.RefreshTokenException;
import com.example.taskmanager.service.AuthService;
import com.example.taskmanager.util.ClientIpResolver;
import com.example.taskmanager.util.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证控制器
 *
 * 完整路径带 context-path：POST /api/auth/login
 *
 * refresh 原串只走 HttpOnly Cookie，任何响应体里都不出现。
 */
@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "认证", description = "登录、注册、刷新、当前用户与注销")
public class AuthController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthService authService;
    private final RefreshTokenCookie refreshTokenCookie;
    private final JwtUtil jwtUtil;
    private final ClientIpResolver clientIpResolver;

    @PostMapping("/login")
    @Operation(summary = "登录", description = "校验用户名密码，返回 JWT，并种 refresh Cookie")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request,
                                       HttpServletRequest httpRequest,
                                       HttpServletResponse response) {
        AuthSession session = authService.login(request, clientIpResolver.resolve(httpRequest));
        refreshTokenCookie.write(response, session.refreshToken());
        return Result.success(session.response());
    }

    @PostMapping("/register")
    @Operation(summary = "注册", description = "创建账号并直接返回 JWT，用户名唯一；恢复码只在这里出现一次")
    public Result<RegisterResponse> register(@Valid @RequestBody RegisterRequest request,
                                             HttpServletResponse response) {
        RegisterSession result = authService.register(request);
        refreshTokenCookie.write(response, result.session().refreshToken());

        // 复制而不是手抄字段：以后 LoginResponse 加字段，这里自动跟上
        RegisterResponse body = new RegisterResponse();
        BeanUtils.copyProperties(result.session().response(), body);
        body.setRecoveryCode(result.recoveryCode());
        return Result.success(body);
    }

    @PostMapping("/refresh")
    @Operation(summary = "刷新 token",
            description = "用 HttpOnly Cookie 里的 refresh token 换新的 access token；每次刷新都会轮换 Cookie")
    public Result<LoginResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        try {
            AuthSession session = authService.refresh(refreshTokenCookie.read(request));
            refreshTokenCookie.write(response, session.refreshToken());
            return Result.success(session.response());
        } catch (RefreshTokenException e) {
            // 死票和重放都把浏览器里的 Cookie 清掉，别让它一直拿同一张票重试
            refreshTokenCookie.clear(response);
            throw e;
        }
    }

    @GetMapping("/me")
    @Operation(summary = "当前用户", description = "返回 token 对应的用户资料，前端用来刷新右上角信息")
    public Result<UserProfileResponse> me(@RequestAttribute("userId") Long userId) {
        return Result.success(authService.getProfile(userId));
    }

    @PostMapping("/logout")
    @Operation(summary = "注销", description = "拉黑 access token，并作废 refresh 会话链；access token 过期后仍可调用")
    public Result<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        String jti = null;
        long ttlSeconds = 0;

        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            try {
                // 只认验签通过且未过期的 token；过期/伪造都不往黑名单里塞
                Claims claims = jwtUtil.parseToken(header.substring(BEARER_PREFIX.length()).trim());
                jti = claims.getId();
                ttlSeconds = jwtUtil.getRemainingSeconds(claims);
            } catch (ExpiredJwtException e) {
                // 已经过期，过滤器本来就会拒绝，黑名单没有意义
                log.debug("注销时 access token 已过期，只作废 refresh 链");
            } catch (JwtException | IllegalArgumentException e) {
                // 非法 token 直接忽略，refresh 链照常作废
                log.debug("注销时 access token 非法，只作废 refresh 链");
            }
        }

        authService.logout(jti, ttlSeconds, refreshTokenCookie.read(request));
        refreshTokenCookie.clear(response);
        return Result.success();
    }

    @PutMapping("/profile")
    @Operation(summary = "编辑资料", description = "改昵称和预设头像，字段不传表示不改；头像传 clearAvatar=true 表示回到昵称首字")
    public Result<UserProfileResponse> updateProfile(
            @RequestAttribute("userId") Long userId,
            @Valid @RequestBody UpdateProfileRequest request) {
        return Result.success(authService.updateProfile(userId, request));
    }

    @PutMapping("/password")
    @Operation(summary = "修改密码", description = "需要当前密码；改完其他设备上的 token 全部失效，当前设备返回新 token")
    public Result<LoginResponse> changePassword(
            @RequestAttribute("userId") Long userId,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletResponse response) {
        AuthSession session = authService.changePassword(userId, request);
        refreshTokenCookie.write(response, session.refreshToken());
        return Result.success(session.response());
    }

    @DeleteMapping("/account")
    @Operation(summary = "注销账号", description = "不可逆：需要密码和手动输入的用户名，会连同该账号的全部任务一起删除")
    public Result<Void> deleteAccount(
            @RequestAttribute("userId") Long userId,
            @RequestAttribute(value = "jti", required = false) String jti,
            @RequestAttribute(value = "tokenRemainingSeconds", required = false) Long ttlSeconds,
            @Valid @RequestBody DeleteAccountRequest request,
            HttpServletResponse response) {
        authService.deleteAccount(userId, request.getPassword(), request.getUsername(),
                jti, ttlSeconds == null ? 0 : ttlSeconds);
        refreshTokenCookie.clear(response);
        return Result.success();
    }
}
