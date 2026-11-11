package com.example.taskmanager.component;

import com.example.taskmanager.config.JwtProperties;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Arrays;

/**
 * refresh Cookie 的读写
 *
 * HttpOnly + SameSite=Strict + Path=/api/auth：
 *   - 前端 JS 读不到长期凭证
 *   - 只在认证接口上发送，不跟任务接口跑
 *   - __Secure- 前缀只在 Secure 打开时使用，本地 HTTP 用普通名
 *
 * 用 __Secure- 而不是 __Host-：__Host- 要求 Path=/，和路径收敛冲突；
 * __Secure- 只要求 Secure，两个目标能同时满足。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshTokenCookie {

    private static final String PATH = "/api/auth";

    private static final String SECURE_PREFIX = "__Secure-";

    private final JwtProperties jwtProperties;
    private final Environment environment;

    /**
     * 启动时校验配置
     *
     * 生产环境带着 Secure=false 跑，等于把长期凭证放在明文 HTTP 上，
     * 一条 WARN 凌晨三点没人看，直接拒绝启动。
     */
    @PostConstruct
    void validateConfig() {
        JwtProperties.Refresh refresh = jwtProperties.getRefresh();
        if (refresh.isCookieSecure()) {
            return;
        }
        log.warn("refresh Cookie 未启用 Secure，只适合本地 HTTP；生产请设置 COOKIE_SECURE=true");
        if (!Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
            return;
        }
        // 没有证书、只能用 IP+HTTP 自用时，知情地打开逃生开关；漏配仍然直接拒绝启动
        if (refresh.isInsecureAllowed()) {
            log.error("========================================================");
            log.error("生产环境显式关闭了 Cookie Secure，refresh 凭证走明文 HTTP");
            log.error("仅限纯 IP + HTTP 的自用场景；密码和 token 都可被同网段嗅探");
            log.error("========================================================");
            return;
        }
        throw new IllegalStateException(
                "生产 profile 下 jwt.refresh.cookie-secure 必须为 true；"
                        + "确认只能用明文 HTTP 时，显式设置 COOKIE_INSECURE_ALLOWED=true");
    }

    /** 实际 Cookie 名：Secure 时带前缀 */
    public String name() {
        JwtProperties.Refresh refresh = jwtProperties.getRefresh();
        return refresh.isCookieSecure() ? SECURE_PREFIX + refresh.getCookieName() : refresh.getCookieName();
    }

    /** 写入或覆盖 refresh Cookie */
    public void write(HttpServletResponse response, String rawToken) {
        JwtProperties.Refresh refresh = jwtProperties.getRefresh();
        ResponseCookie cookie = ResponseCookie.from(name(), rawToken)
                .httpOnly(true)
                .secure(refresh.isCookieSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(Duration.ofDays(refresh.getExpirationDays()))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /** 清掉 refresh Cookie，失败路径也要清，避免浏览器一直拿死票重试 */
    public void clear(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(name(), "")
                .httpOnly(true)
                .secure(jwtProperties.getRefresh().isCookieSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /** 读取 refresh 原串，没有返回 null */
    public String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String cookieName = name();
        return Arrays.stream(cookies)
                .filter(cookie -> cookieName.equals(cookie.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }
}
