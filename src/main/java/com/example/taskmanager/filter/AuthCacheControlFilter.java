package com.example.taskmanager.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 认证响应禁止缓存
 *
 * 登录/刷新响应里有 access token，代理或浏览器缓存下来等于把凭证留在中间层。
 * 放在 SecurityHeadersFilter 之后、JwtAuthFilter 之前（HIGHEST_PRECEDENCE + 5），
 * 这样 401 也带得上 no-store。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class AuthCacheControlFilter extends OncePerRequestFilter {

    private static final String AUTH_PREFIX = "/auth/";
    private static final String ADMIN_PREFIX = "/admin/";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        String path = (contextPath == null || contextPath.isEmpty())
                ? uri : uri.substring(contextPath.length());
        // 管理接口的响应里有临时密码和恢复码明文，中间层缓存下来就是多一份泄漏面
        return !path.startsWith(AUTH_PREFIX) && !path.startsWith(ADMIN_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        filterChain.doFilter(request, response);
    }
}
