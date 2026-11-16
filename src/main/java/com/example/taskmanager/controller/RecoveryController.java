package com.example.taskmanager.controller;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.dto.RecoveryCodeRequest;
import com.example.taskmanager.dto.RecoveryCodeResponse;
import com.example.taskmanager.dto.RecoveryResetRequest;
import com.example.taskmanager.service.AuthService;
import com.example.taskmanager.util.ClientIpResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 账号恢复
 *
 * 两个接口语义完全不同，别混：
 *   - /auth/recovery/reset  匿名，用恢复码换一次重置密码的机会
 *   - /auth/recovery-code   登录 + 验当前密码，生成新码并作废旧码（只生成，不查询）
 */
@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "账号恢复", description = "恢复码自助重置密码")
public class RecoveryController {

    private final AuthService authService;
    private final ClientIpResolver clientIpResolver;

    @PostMapping("/recovery/reset")
    @Operation(summary = "用恢复码重置密码",
            description = "匿名接口；成功后所有会话失效，恢复码立即作废，需要重新登录")
    public Result<Void> reset(@Valid @RequestBody RecoveryResetRequest request,
                              HttpServletRequest httpRequest) {
        authService.resetPasswordByRecoveryCode(request, clientIpResolver.resolve(httpRequest));
        return Result.success();
    }

    @PostMapping("/recovery-code")
    @Operation(summary = "重新生成恢复码",
            description = "要验当前密码；旧码立即作废，本接口永远不返回库里已有的码")
    public Result<RecoveryCodeResponse> regenerate(@RequestAttribute("userId") Long userId,
                                                   @Valid @RequestBody RecoveryCodeRequest request) {
        String recoveryCode = authService.regenerateRecoveryCode(userId, request.getPassword());
        return Result.success(new RecoveryCodeResponse(recoveryCode));
    }
}
