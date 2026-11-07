package com.example.taskmanager.filter;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.constant.Constants;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 请求体大小上限
 *
 * 业务字段最长也就 500 字，正常请求不可能到 1MB。不设上限的话，
 * 一个超大 JSON 会先被完整读进内存再交给 Jackson，解析失败还要打一堆日志，
 * 是现成的内存放大入口。
 *
 * 放在 JwtAuthFilter 之前（HIGHEST_PRECEDENCE + 5），这样连未登录的超大请求
 * 也不会先做一次 token 校验和白名单匹配。
 *
 * 局限：只检查 Content-Length。chunked 传输不带长度，这里放行；
 * 真要做到严格限制得在 Tomcat 连接器层配 maxSwallowSize，练手项目先这样。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
@RequiredArgsConstructor
public class RequestSizeLimitFilter extends OncePerRequestFilter {

    /** 1MB：任务接口最大合法请求体不到 1KB，留足三个数量级的余量 */
    private static final long MAX_BODY_BYTES = 1024 * 1024;

    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long length = request.getContentLengthLong();
        if (length > MAX_BODY_BYTES) {
            log.warn("请求体过大被拒绝: uri={}, length={}", request.getRequestURI(), length);
            response.setStatus(Constants.HttpStatus.PAYLOAD_TOO_LARGE);
            response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(objectMapper.writeValueAsString(
                    Result.fail(Constants.ErrorCode.PARAM_ERROR, "请求体过大，最大允许 1MB")));
            return;
        }
        filterChain.doFilter(request, response);
    }
}
