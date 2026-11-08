package com.example.taskmanager.controller;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.example.taskmanager.util.TokenHashUtil;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * refresh token 集成测试
 *
 * @Transactional 让每个用例回滚；需要模拟"时间过去了"的用例直接改库里的时间字段。
 * 用户的 id 一律用 JDBC 取：过滤器里的 MyBatis 一级缓存和测试共用 SqlSession，
 * 走 /auth/me 可能读到改库之前的快照。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "jwt.refresh.cookie-secure=false"
})
class AuthRefreshTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtProperties jwtProperties;

    private final String username = "refresh_" + UUID.randomUUID().toString().replace("-", "");
    private final String password = "refresh123";

    /* ---------------- 工具 ---------------- */

    private MvcResult register() throws Exception {
        return mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
    }

    private MvcResult login() throws Exception {
        return mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private String tokenOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private String cookieName() {
        return jwtProperties.getRefresh().getCookieName();
    }

    private Cookie cookieOf(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(cookieName());
        assertNotNull(cookie, "响应里应该有 refresh Cookie");
        return cookie;
    }

    private MvcResult refresh(Cookie cookie) throws Exception {
        return mockMvc.perform(post("/auth/refresh").cookie(cookie)).andReturn();
    }

    private long userId() {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM sys_user WHERE username = ?", Long.class, username);
    }

    private int countUnrotated(long userId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE user_id = ? AND rotated_at IS NULL",
                Integer.class, userId);
    }

    /* ---------------- 签发与刷新 ---------------- */

    @Test
    void loginShouldSetHttpOnlyCookieAndNotLeakRefreshToken() throws Exception {
        MvcResult result = register();
        Cookie cookie = cookieOf(result);

        assertEquals("taskflow-refresh", cookie.getName());
        assertEquals("/api/auth", cookie.getPath());
        assertEquals(7 * 24 * 3600, cookie.getMaxAge());

        // MockHttpServletResponse 会把 Set-Cookie 头解析成 Cookie，但 HttpOnly/SameSite 没有 getter
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertNotNull(setCookie);
        assertTrue(setCookie.contains("HttpOnly"), "实际 Set-Cookie: " + setCookie);
        assertTrue(setCookie.contains("SameSite=Strict"), "实际 Set-Cookie: " + setCookie);

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains(cookie.getValue()), "响应体不能带 refresh 原串");
    }

    @Test
    void refreshShouldRotateCookieAndIssueUsableAccessToken() throws Exception {
        Cookie first = cookieOf(register());

        MvcResult refreshed = refresh(first);
        assertEquals(200, refreshed.getResponse().getStatus());
        Cookie second = cookieOf(refreshed);
        assertNotEquals(first.getValue(), second.getValue(), "每次刷新都要换新票");

        // refresh 响应不允许被缓存
        mockMvc.perform(post("/auth/refresh").cookie(second))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")));

        String newToken = tokenOf(refreshed);
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    @Test
    void reuseWithinGraceShouldReturnSameNewTokenAndNotFork() throws Exception {
        Cookie first = cookieOf(register());

        MvcResult firstRefresh = refresh(first);
        Cookie second = cookieOf(firstRefresh);

        // 另一个标签页拿着同一张旧票，几毫秒后再刷新
        MvcResult secondRefresh = refresh(first);
        Cookie again = cookieOf(secondRefresh);

        assertEquals(second.getValue(), again.getValue(), "宽限期必须拿回同一张新票");
        assertEquals(1, countUnrotated(userId()), "宽限不能插出第二张新票");
    }

    /* ---------------- 重放与过期语义 ---------------- */

    @Test
    void reuseAfterGraceShouldRevokeWholeFamily() throws Exception {
        Cookie first = cookieOf(register());
        Cookie second = cookieOf(refresh(first));

        // 把轮换时间往前拨 6 秒，超出 5 秒宽限
        jdbcTemplate.update("UPDATE refresh_token SET rotated_at = ? WHERE token_hash = ?",
                LocalDateTime.now().minusSeconds(6), TokenHashUtil.sha256Hex(first.getValue()));

        mockMvc.perform(post("/auth/refresh").cookie(first))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_TOKEN_REUSED));

        // 重放触发整链作废，最新的那张票也不能再用
        mockMvc.perform(post("/auth/refresh").cookie(second))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));
    }

    @Test
    void expiredSingleTokenShouldNotKillTheFamily() throws Exception {
        Cookie first = cookieOf(register());
        Cookie second = cookieOf(refresh(first));

        jdbcTemplate.update("UPDATE refresh_token SET expires_at = ? WHERE token_hash = ?",
                LocalDateTime.now().minusSeconds(1), TokenHashUtil.sha256Hex(first.getValue()));

        mockMvc.perform(post("/auth/refresh").cookie(first))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_TOKEN_INVALID));

        // 同 family 的当前票还能用：死票不该把活跃会话踢下线
        assertEquals(200, refresh(second).getResponse().getStatus());
    }

    @Test
    void familyAbsoluteExpiryShouldRevokeFamily() throws Exception {
        Cookie first = cookieOf(register());
        Cookie second = cookieOf(refresh(first));

        jdbcTemplate.update("UPDATE refresh_token SET family_expires_at = ? WHERE user_id = ?",
                LocalDateTime.now().minusSeconds(1), userId());

        mockMvc.perform(post("/auth/refresh").cookie(second))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));

        // 第二次来还是 30014，不会退化成 30012
        mockMvc.perform(post("/auth/refresh").cookie(second))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));
    }

    @Test
    void refreshWithoutCookieShouldFailWithInvalid() throws Exception {
        mockMvc.perform(post("/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_TOKEN_INVALID));
    }

    /* ---------------- 注销、改密、禁用、删号 ---------------- */

    @Test
    void logoutShouldWorkWithoutValidAccessTokenAndKillRefreshChain() throws Exception {
        Cookie cookie = cookieOf(register());

        // 不带头也能退出：/auth/logout 已进白名单
        mockMvc.perform(post("/auth/logout").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        mockMvc.perform(post("/auth/refresh").cookie(cookie))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));
    }

    @Test
    void changePasswordShouldKillOtherDevicesAndKeepCurrentOne() throws Exception {
        MvcResult firstLogin = register();
        String firstToken = tokenOf(firstLogin);
        Cookie firstCookie = cookieOf(firstLogin);

        // 第二台设备
        Cookie secondCookie = cookieOf(login());

        MvcResult changed = mockMvc.perform(put("/auth/password")
                        .header("Authorization", "Bearer " + firstToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"" + password + "\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
        Cookie currentCookie = cookieOf(changed);

        mockMvc.perform(post("/auth/refresh").cookie(secondCookie))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));

        // 当前设备换了新链，能继续刷新
        assertEquals(200, refresh(currentCookie).getResponse().getStatus());

        // 旧 Cookie 也失效
        mockMvc.perform(post("/auth/refresh").cookie(firstCookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disabledUserShouldBeRejectedAndFamilyRevoked() throws Exception {
        Cookie cookie = cookieOf(register());
        long userId = userId();

        jdbcTemplate.update("UPDATE sys_user SET status = 0 WHERE id = ?", userId);

        mockMvc.perform(post("/auth/refresh").cookie(cookie))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.UNAUTHORIZED));

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE user_id = ? AND revoked_at IS NOT NULL",
                Integer.class, userId));
    }

    @Test
    void deleteAccountShouldRemoveRefreshRows() throws Exception {
        MvcResult login = register();
        Cookie cookie = cookieOf(login);
        long userId = userId();

        mockMvc.perform(delete("/auth/account")
                        .header("Authorization", "Bearer " + tokenOf(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + password + "\",\"username\":\"" + username + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE user_id = ?", Integer.class, userId));

        // 清 Cookie 写的是空值 + Max-Age=0；MockHttpServletResponse 会解析成 Cookie 对象，
        // 所以不是 getCookie 返回 null
        MvcResult afterDelete = refresh(cookie);
        assertEquals(401, afterDelete.getResponse().getStatus());
        Cookie cleared = afterDelete.getResponse().getCookie(cookieName());
        assertNotNull(cleared);
        assertEquals("", cleared.getValue());
        assertEquals(0, cleared.getMaxAge());
    }

    /* ---------------- 白名单 ---------------- */

    @Test
    void whitelistShouldStayExact() throws Exception {
        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.UNAUTHORIZED));

        mockMvc.perform(put("/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"aaaaaa\",\"newPassword\":\"bbbbbb\"}"))
                .andExpect(status().isUnauthorized());

        // 能进到控制器并回 30012，说明 /auth/refresh 确实在白名单里
        mockMvc.perform(post("/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_TOKEN_INVALID));
    }
}
