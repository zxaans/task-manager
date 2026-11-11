package com.example.taskmanager.component;

import com.example.taskmanager.config.JwtProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * refresh Cookie 的属性和启动校验
 *
 * 这几条决定了长期凭证会不会被 JS 读到、会不会跟着任务接口一起发出去，
 * 以及生产误配时是带着 WARN 跑还是直接启动失败。
 */
class RefreshTokenCookieTest {

    private JwtProperties properties(boolean secure) {
        JwtProperties properties = new JwtProperties();
        properties.getRefresh().setCookieSecure(secure);
        return properties;
    }

    private RefreshTokenCookie cookie(boolean secure, String... activeProfiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(activeProfiles);
        return new RefreshTokenCookie(properties(secure), environment);
    }

    @Test
    void localCookieShouldUsePlainNameAndKeepHardeningFlags() {
        RefreshTokenCookie cookie = cookie(false);
        assertEquals("taskflow-refresh", cookie.name());

        MockHttpServletResponse response = new MockHttpServletResponse();
        cookie.write(response, "raw-token");

        String header = response.getHeader("Set-Cookie");
        assertTrue(header.contains("HttpOnly"), header);
        assertTrue(header.contains("SameSite=Strict"), header);
        assertTrue(header.contains("Path=/api/auth"), header);
        assertTrue(header.contains("Max-Age=604800"), header);
        assertFalse(header.contains("__Secure-"), header);
        assertFalse(header.contains("; Secure"), header);
    }

    @Test
    void secureCookieShouldUsePrefixAndSecureFlag() {
        RefreshTokenCookie cookie = cookie(true);
        assertEquals("__Secure-taskflow-refresh", cookie.name());

        MockHttpServletResponse response = new MockHttpServletResponse();
        cookie.write(response, "raw-token");

        String header = response.getHeader("Set-Cookie");
        assertTrue(header.startsWith("__Secure-taskflow-refresh="), header);
        assertTrue(header.contains("; Secure"), header);
        // __Secure- 只要求 Secure，不限制 Path，路径收敛必须保留
        assertTrue(header.contains("Path=/api/auth"), header);
    }

    @Test
    void clearShouldWriteEmptyValueAndZeroAge() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        cookie(false).clear(response);

        String header = response.getHeader("Set-Cookie");
        assertTrue(header.startsWith("taskflow-refresh=;"), header);
        assertTrue(header.contains("Max-Age=0"), header);
    }

    @Test
    void insecureCookieIsToleratedLocallyButFatalInProd() {
        // 本地没有 prod profile：只打 WARN，应用照常启动
        assertDoesNotThrow(() -> cookie(false).validateConfig());

        // 生产带 false 直接拒绝启动，别指望凌晨有人看日志
        RefreshTokenCookie prod = cookie(false, "prod");
        IllegalStateException e = assertThrows(IllegalStateException.class, prod::validateConfig);
        assertTrue(e.getMessage().contains("cookie-secure"));
    }

    @Test
    void prodCanExplicitlyAllowInsecureCookie() {
        JwtProperties properties = properties(false);
        properties.getRefresh().setInsecureAllowed(true);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        RefreshTokenCookie cookie = new RefreshTokenCookie(properties, environment);

        // 逃生开关打开后允许启动，但仍是明文——这是知情降级，不是默认行为
        assertDoesNotThrow(cookie::validateConfig);
        // 开关只管「允许启动」，不会把 Secure 打开：名字必须同步退回普通前缀，
        // 否则浏览器会因为 __Secure- 却没有 Secure 直接拒收 Cookie
        assertEquals("taskflow-refresh", cookie.name());
    }

    @Test
    void secureCookieSkipsProdValidation() {
        JwtProperties properties = properties(true);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        RefreshTokenCookie cookie = new RefreshTokenCookie(properties, environment);

        assertDoesNotThrow(cookie::validateConfig);
    }
}
