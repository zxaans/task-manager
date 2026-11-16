package com.example.taskmanager.config;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.constant.Constants;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.nio.charset.StandardCharsets;

/**
 * 管理接口的角色校验
 *
 * 角色从 JwtAuthFilter 挂到 request 的 role 属性读，那是每请求查库拿到的当前值，
 * 不信 JWT payload——踢掉管理员权限立刻生效。
 *
 * 403 必须自己写，不能抛 BusinessException：项目约定业务异常统一转 HTTP 200 + code，
 * 抛出去会变成 200/30019，和「权限不足」的语义不符，测试按 403 断言也会挂。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminInterceptor implements HandlerInterceptor {

    private final ObjectMapper objectMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        Object role = request.getAttribute("role");
        if (role instanceof Integer && ((Integer) role) == Constants.UserRole.ADMIN) {
            return true;
        }

        log.warn("非管理员访问管理接口: path={}", request.getRequestURI());
        response.setStatus(Constants.HttpStatus.FORBIDDEN);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(
                Result.fail(Constants.ErrorCode.ADMIN_REQUIRED, "需要管理员权限")));
        return false;
    }
}
