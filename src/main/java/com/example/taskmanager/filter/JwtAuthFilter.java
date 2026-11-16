package com.example.taskmanager.filter;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.mapper.SysUserMapper;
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
import java.util.Set;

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

    /**
     * 强制改密期间仍然放行的路径
     *
     * 只有三条：改密码（不然用户永远出不去）、查资料（前端要拿资料渲染改密框）、退出。
     * logout 本来就在 jwt.whitelist 里、根本不进过滤器，列在这里是文档性冗余，
     * 哪天有人把它移出白名单时仍然安全。
     */
    private static final Set<String> PASSWORD_CHANGE_ALLOWED_PATHS =
            Set.of("/auth/password", "/auth/me", "/auth/logout");

    private final JwtUtil jwtUtil;
    private final JwtProperties jwtProperties;
    private final ObjectMapper objectMapper;
    private final TokenBlacklistService tokenBlacklistService;
    private final SysUserMapper sysUserMapper;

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

            // 每次请求查一次用户：账号被注销、token 版本被顶掉、账号被禁用，都靠这一步拦住。
            // 代价是一次主键查询。练手项目里这点开销无所谓，真上量再把这列缓存进 Redis。
            long userId = Long.parseLong(claims.getSubject());
            SysUser user;
            try {
                user = sysUserMapper.selectById(userId);
            } catch (DataAccessException e) {
                log.error("用户状态查询失败，拒绝本次请求: {}", e.getMessage());
                writeError(response, Constants.HttpStatus.SERVICE_UNAVAILABLE, Constants.ErrorCode.SYSTEM_ERROR,
                        "认证服务暂不可用，请稍后重试");
                return;
            }

            // 账号注销后，手里残留的 token 签名依然合法，这里必须按"不存在"拒绝
            if (user == null) {
                writeError(response, Constants.HttpStatus.UNAUTHORIZED, Constants.ErrorCode.UNAUTHORIZED,
                        "账号不存在或已注销");
                return;
            }

            // 改密码会把 token_version +1，老 token 的 ver 就对不上了
            if (user.getTokenVersion() != null && user.getTokenVersion().longValue() != tokenVersionOf(claims)) {
                writeError(response, Constants.HttpStatus.UNAUTHORIZED, Constants.ErrorCode.TOKEN_STALE,
                        "登录状态已更新，请重新登录");
                return;
            }

            if (!Integer.valueOf(Constants.UserStatus.ENABLED).equals(user.getStatus())) {
                writeError(response, Constants.HttpStatus.UNAUTHORIZED, Constants.ErrorCode.UNAUTHORIZED,
                        "账号已被禁用");
                return;
            }

            // 管理员重置密码后置位：除改密、查资料、退出以外一律拦住。
            // 管理员知道临时密码，不强制改就等于「管理员永远知道用户密码」。
            if (Integer.valueOf(1).equals(user.getMustChangePassword())
                    && !PASSWORD_CHANGE_ALLOWED_PATHS.contains(path)) {
                writeError(response, Constants.HttpStatus.FORBIDDEN,
                        Constants.ErrorCode.MUST_CHANGE_PASSWORD, "请先修改密码");
                return;
            }

            // 身份信息挂 request，后续代码直接取；不用 ThreadLocal，省掉忘记清理的坑
            request.setAttribute("userId", userId);
            request.setAttribute("username", claims.get("username", String.class));
            request.setAttribute("jti", jti);
            // 角色每请求都来自数据库当前值：踢掉管理员权限立刻生效，不信 token payload
            request.setAttribute("role", user.getRole() == null
                    ? Constants.UserRole.NORMAL : user.getRole());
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

    /**
     * 取 token 里的版本号。
     * 旧版本签发的 token 没有 ver，按 0 处理：老数据默认版本也是 0，
     * 所以升级不会把已登录的人全踢出去，只有真改过密码的才失效。
     */
    private long tokenVersionOf(Claims claims) {
        Object raw = claims.get("ver");
        return raw instanceof Number ? ((Number) raw).longValue() : 0L;
    }

    private void writeError(HttpServletResponse response, int httpStatus, int code, String message) throws IOException {
        response.setStatus(httpStatus);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(Result.fail(code, message)));
    }
}
