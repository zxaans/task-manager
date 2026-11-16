package com.example.taskmanager.controller;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.mapper.SysUserMapper;
import com.example.taskmanager.support.InMemoryRecoveryAttemptService;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 恢复码链路：注册发码、自助重置、码用一次就废、重新生成
 *
 * 用户名每个用例独立，避免唯一索引和限流计数互相干扰。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + RecoveryCodeTest.TEST_SECRET)
class RecoveryCodeTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    private static final String PASSWORD = "Passw0rd!2026";
    private static final String NEW_PASSWORD = "NewPassw0rd!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private InMemoryRecoveryAttemptService recoveryAttemptService;

    @Autowired
    private JwtProperties jwtProperties;

    @BeforeEach
    void resetLimiter() {
        recoveryAttemptService.resetAll();
    }

    /* ---------------- 注册 ---------------- */

    @Test
    void registerShouldReturnRecoveryCodeAndStoreOnlyHash() throws Exception {
        String username = uniqueName();
        MvcResult result = register(username);

        String code = text(result, "$.data.recoveryCode");
        assertNotNull(code);
        assertEquals(23, code.length(), "XXXXX-XXXXX-XXXXX-XXXXX");

        SysUser user = sysUserMapper.selectByUsername(username);
        assertNotNull(user.getRecoveryCodeHash());
        assertNotEquals(code, user.getRecoveryCodeHash(), "库里不能是明文");
        assertEquals(64, user.getRecoveryCodeHash().length(), "SHA-256 十六进制");

        // 登录响应不该带恢复码
        MvcResult login = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(username, PASSWORD)))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
        assertFalse(login.getResponse().getContentAsString().contains("recoveryCode"));
    }

    /* ---------------- 自助重置 ---------------- */

    @Test
    void resetShouldSwapPasswordAndKillOldSessions() throws Exception {
        String username = uniqueName();
        MvcResult registration = register(username);
        String token = text(registration, "$.data.token");
        String code = text(registration, "$.data.recoveryCode");

        reset(username, code, NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        // 旧密码失效、新密码可用
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body(username, PASSWORD)))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.LOGIN_FAILED));
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body(username, NEW_PASSWORD)))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        // 旧 access token 版本过期
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TOKEN_STALE));

        // 码用后作废
        assertNull(sysUserMapper.selectByUsername(username).getRecoveryCodeHash());
    }

    @Test
    void resetShouldAlsoKillRefreshChain() throws Exception {
        String username = uniqueName();
        MvcResult registration = register(username);
        String code = text(registration, "$.data.recoveryCode");

        Cookie refreshCookie = registration.getResponse()
                .getCookie(jwtProperties.getRefresh().getCookieName());
        assertNotNull(refreshCookie, "注册响应应该种 refresh Cookie");

        reset(username, code, NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        // token_version 只拦 access token，refresh 链必须单独撤销：
        // 不撤的话旧设备拿着 Cookie 30 天内还能换出新 token
        mockMvc.perform(post("/auth/refresh").cookie(refreshCookie))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));
    }

    @Test
    void sameCodeShouldNotWorkTwice() throws Exception {
        String username = uniqueName();
        String code = text(register(username), "$.data.recoveryCode");

        reset(username, code, NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        reset(username, code, "AnotherPass1")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.RECOVERY_CODE_INVALID));
    }

    @Test
    void wrongCodeAndUnknownUserShouldLookIdentical() throws Exception {
        String username = uniqueName();
        register(username);

        MvcResult wrongCode = reset(username, "AAAAA-BBBBB-CCCCC-DDDDD", NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.RECOVERY_CODE_INVALID))
                .andReturn();
        MvcResult unknownUser = reset(uniqueName(), "AAAAA-BBBBB-CCCCC-DDDDD", NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.RECOVERY_CODE_INVALID))
                .andReturn();

        assertEquals(text(wrongCode, "$.message"), text(unknownUser, "$.message"),
                "两种失败必须同一句话，否则等于送枚举");
    }

    @Test
    void weakPasswordShouldBeRejectedWithoutBurningTheCode() throws Exception {
        String username = uniqueName();
        String code = text(register(username), "$.data.recoveryCode");

        reset(username, code, "12345678")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));

        // 码没被消耗：换成合规密码还能用
        reset(username, code, NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    @Test
    void codeShouldBeCaseAndSeparatorInsensitive() throws Exception {
        String username = uniqueName();
        String code = text(register(username), "$.data.recoveryCode");
        String messy = code.toLowerCase().replace("-", " ");

        reset(username, messy, NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    /* ---------------- 重新生成 ---------------- */

    @Test
    void regenerateShouldInvalidateOldCode() throws Exception {
        String username = uniqueName();
        MvcResult registration = register(username);
        String token = text(registration, "$.data.token");
        String oldCode = text(registration, "$.data.recoveryCode");

        String body = mockMvc.perform(post("/auth/recovery-code")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        String newCode = JsonPath.read(body, "$.data.recoveryCode");

        assertNotEquals(oldCode, newCode, "返回的必须是新生成的码");

        reset(username, oldCode, NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.RECOVERY_CODE_INVALID));
        reset(username, newCode, NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    @Test
    void regenerateShouldRequireCurrentPassword() throws Exception {
        String username = uniqueName();
        String token = text(register(username), "$.data.token");

        mockMvc.perform(post("/auth/recovery-code")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"wrong-password\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PASSWORD_WRONG));
    }

    /* ---------------- 限流 ---------------- */

    @Test
    void fiveFailuresShouldLockTheAccount() throws Exception {
        String username = uniqueName();
        register(username);

        for (int i = 0; i < 5; i++) {
            reset(username, "AAAAA-BBBBB-CCCCC-DDDDD", NEW_PASSWORD)
                    .andExpect(jsonPath("$.code").value(Constants.ErrorCode.RECOVERY_CODE_INVALID));
        }

        reset(username, "AAAAA-BBBBB-CCCCC-DDDDD", NEW_PASSWORD)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.RECOVERY_RATE_LIMITED));
    }

    /* ---------------- 工具方法 ---------------- */

    private String uniqueName() {
        return "rc" + Math.abs(System.nanoTime() % 100_000_000L);
    }

    private MvcResult register(String username) throws Exception {
        return mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(username, PASSWORD)))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
    }

    private ResultActions reset(String username, String code, String newPassword) throws Exception {
        return mockMvc.perform(post("/auth/recovery/reset")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"recoveryCode\":\"" + code
                        + "\",\"newPassword\":\"" + newPassword + "\"}"));
    }

    private String body(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    private String text(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }

    private String text(ResultActions actions, String path) throws Exception {
        return text(actions.andReturn(), path);
    }
}
