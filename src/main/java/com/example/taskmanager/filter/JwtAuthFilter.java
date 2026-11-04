package com.example.taskmanager.filter;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.service.TokenBlacklistService;
import com.example.taskmanager.util.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * JWT 鉴权过滤器
 *
 * 流程：白名单放行 -> 取 Authorization: Bearer &lt;token&gt; -> 校验 -> 通过则把身份挂到 request 上
 *
 * 为什么认证失败用 401，而业务异常仍是 200 + code：
 * 401 是协议层语义，前端拦截器可以统一按它跳登录；业务错误依旧走 GlobalExceptionHandler。
 * Filter 跑在 DispatcherServlet 之前，@RestControllerAdvice 捕获不到这里的异常，
 * 所以失败响应必须在这个类里自己写出去。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String AUTH_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtUtil jwtUtil;
    private final JwtProperties jwtProperties;
    private final ObjectMapper objectMapper;
    private final TokenBlacklistService tokenBlacklistService;

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = resolvePath(request);

        // 预检请求不带 Authorization，必须放行；白名单里的接口（登录、文档）也不需要登录
        if ("OPTIONS".equalsIgnoreCase(request.getMethod()) || isWhitelisted(path)) {
            chain.doFilter(request, response);
            return;
        }

        String header = request.getHeader(AUTH_HEADER);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            writeError(response, Constants.HttpStatus.UNAUTHORIZED, Constants.ErrorCode.UNAUTHORIZED,
                    "未登录或 token 缺失");
            return;
        }

        String token = header.substring(BEARER_PREFIX.length()).trim();
        try {
            Claims claims = jwtUtil.parseToken(token);

            // 注销后的 token 签名仍然合法，必须在签名校验之后再看一眼黑名单。
            // Redis 查询失败时选择拒绝（fail-closed）：宁可暂时不可用，也不能让已注销的 token 复活。
            String jti = claims.getId();
            if (jti != null) {
                try {
                    if (tokenBlacklistService.isRevoked(jti)) {
                        log.debug("token 已注销: jti={}", jti);
                        writeError(response, Constants.HttpStatus.UNAUTHORIZED, Constants.ErrorCode.TOKEN_REVOKED,
                                "登录已失效，请重新登录");
                        return;
                    }
                } catch (DataAccessException e) {
                    log.error("token 黑名单查询失败，拒绝本次请求: {}", e.getMessage());
                    writeError(response, Constants.HttpStatus.SERVICE_UNAVAILABLE, Constants.ErrorCode.SYSTEM_ERROR,
                            "认证服务暂不可用，请稍后重试");
                    return;
                }
            }

            // 身份信息挂 request，后续代码直接取；不用 ThreadLocal，省掉忘记清理的坑
            request.setAttribute("userId", Long.valueOf(claims.getSubject()));
            request.setAttribute("username", claims.get("username", String.class));
            request.setAttribute("jti", jti);
            request.setAttribute("tokenRemainingSeconds", jwtUtil.getRemainingSeconds(claims));
            chain.doFilter(request, response);
        } catch (ExpiredJwtException e) {
            log.debug("token 已过期: {}", e.getMessage());
            writeError(response, Constants.HttpStatus.UNAUTHORIZED, Constants.ErrorCode.TOKEN_EXPIRED,
                    "token 已过期，请重新登录");
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("token 无效: {}", e.getMessage());
            writeError(response, Constants.HttpStatus.UNAUTHORIZED, Constants.ErrorCode.TOKEN_INVALID, "token 无效");
        }
    }

    /**
     * 取相对 context-path 的路径。
     * 真实环境 requestURI 是 /api/tasks，contextPath 是 /api；MockMvc 里 contextPath 为空。
     * 统一用 requestURI 减去 contextPath，两种环境都能对上白名单。
     */
    private String resolvePath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        return (contextPath == null || contextPath.isEmpty()) ? uri : uri.substring(contextPath.length());
    }

    private boolean isWhitelisted(String path) {
        return jwtProperties.getWhitelist().stream()
                .anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    private void writeError(HttpServletResponse response, int httpStatus, int code, String message) throws IOException {
        response.setStatus(httpStatus);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(Result.fail(code, message)));
    }
}
