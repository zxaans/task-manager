package com.example.taskmanager.controller;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.mapper.SysUserMapper;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 强制改密拦截
 *
 * 两个方向都要断言：
 *   - 该拦的拦住（任务列表 403 + 30018）
 *   - 该放行的放行（改密、me），否则用户永远出不去
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + ForcePasswordChangeTest.TEST_SECRET)
class ForcePasswordChangeTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";
    private static final String PASSWORD = "Passw0rd!2026";
    private static final String NEW_PASSWORD = "NewPassw0rd!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private JwtProperties jwtProperties;

    @Test
    void mustChangePasswordShouldBlockEverythingButTheEscapeHatch() throws Exception {
        // 管理员角色 + 目标用户
        String adminName = uniqueName();
        String adminToken = register(adminName);
        long adminId = userIdOf(adminToken);
        sysUserMapper.updateRole(adminId, Constants.UserRole.ADMIN);

        String target = uniqueName();
        MvcResult registration = registerRaw(target);
        long targetId = userIdOf(body(registration, "$.data.token"));

        MvcResult reset = mockMvc.perform(post("/admin/users/" + targetId + "/reset-password")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
        String tempPassword = body(reset, "$.data.tempPassword");

        // 用临时密码登录：能登录，但带着强制改密标记
        MvcResult login = mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + target + "\",\"password\":\"" + tempPassword + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.mustChangePassword").value(true))
                .andReturn();
        String tempToken = body(login, "$.data.token");
        Cookie refreshCookie = login.getResponse().getCookie(jwtProperties.getRefresh().getCookieName());
        assertNotNull(refreshCookie);

        // 该拦的：任务列表 403 + 30018
        mockMvc.perform(get("/tasks").header("Authorization", "Bearer " + tempToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.MUST_CHANGE_PASSWORD));

        // 该放行的：查资料
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + tempToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.mustChangePassword").value(true));

        // 改密之后放行
        MvcResult changed = mockMvc.perform(put("/auth/password")
                        .header("Authorization", "Bearer " + tempToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"" + tempPassword + "\",\"newPassword\":\""
                                + NEW_PASSWORD + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
        String freshToken = body(changed, "$.data.token");

        mockMvc.perform(get("/tasks").header("Authorization", "Bearer " + freshToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + freshToken))
                .andExpect(jsonPath("$.data.mustChangePassword").value(false));

        // 改密之前的 token 与新票并存：旧票版本过期
        mockMvc.perform(get("/tasks").header("Authorization", "Bearer " + tempToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TOKEN_STALE));

        // 管理员重置时撤销过 refresh 链；改密又换了一轮，这里只断言旧 Cookie 已不能再用
        mockMvc.perform(post("/auth/refresh").cookie(refreshCookie))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));
    }

    @Test
    void resetShouldAlsoInvalidateRefreshChainBeforeLogin() throws Exception {
        String adminName = uniqueName();
        String adminToken = register(adminName);
        sysUserMapper.updateRole(userIdOf(adminToken), Constants.UserRole.ADMIN);

        String target = uniqueName();
        MvcResult registration = registerRaw(target);
        long targetId = userIdOf(body(registration, "$.data.token"));
        Cookie oldCookie = registration.getResponse().getCookie(jwtProperties.getRefresh().getCookieName());
        assertNotNull(oldCookie);

        mockMvc.perform(post("/admin/users/" + targetId + "/reset-password")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        mockMvc.perform(post("/auth/refresh").cookie(oldCookie))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));
    }

    /* ---------------- 工具方法 ---------------- */

    private String uniqueName() {
        return "fp" + Math.abs(System.nanoTime() % 100_000_000L) + (int) (Math.random() * 9);
    }

    private MvcResult registerRaw(String username) throws Exception {
        return mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
    }

    private String register(String username) throws Exception {
        return body(registerRaw(username), "$.data.token");
    }

    private long userIdOf(String token) throws Exception {
        String body = mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(body, "$.data.id");
        return id.longValue();
    }

    private String body(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }
}
