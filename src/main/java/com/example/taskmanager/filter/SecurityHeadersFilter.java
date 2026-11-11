package com.example.taskmanager.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 给所有响应补安全头
 *
 * 顺序放在 JwtAuthFilter 之前（HIGHEST_PRECEDENCE），这样 401、404 也能带上头，
 * 不会出现"报错响应反而没有防护"的情况。
 *
 * CSP 的取舍：
 *   - script-src 只允许 'self'：前端没有内联 <script>，不需要 unsafe-inline
 *   - style-src 放 'unsafe-inline'：app.js 里错误态用 style="..." 拼过内联样式，
 *     先兼容现状；以后把那处内联样式改成 class，就能收掉 unsafe-inline
 *   - img-src 放 data:：common.css 用 data:image/svg+xml 画下拉箭头
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    private static final String CSP =
            "default-src 'self'; "
                    + "img-src 'self' data:; "
                    + "style-src 'self' 'unsafe-inline'; "
                    + "script-src 'self'; "
                    + "connect-src 'self'; "
                    + "frame-ancestors 'none'; "
                    + "base-uri 'self'; "
                    + "form-action 'self'";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Content-Security-Policy", CSP);
        // 只在真正走 HTTPS 时下发：反代会带 X-Forwarded-Proto，直连看 isSecure。
        // 纯 HTTP 下发 HSTS 没意义，浏览器也不会认。
        if (request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"))) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
        }
        filterChain.doFilter(request, response);
    }
}
