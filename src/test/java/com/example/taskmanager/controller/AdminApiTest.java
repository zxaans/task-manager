package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.mapper.SysUserMapper;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.jayway.jsonpath.JsonPath;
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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理接口的权限矩阵与边界
 *
 * 权限判断来自数据库当前角色（过滤器每请求查库），所以测试里提升角色后不用重新登录。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + AdminApiTest.TEST_SECRET)
class AdminApiTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";
    private static final String PASSWORD = "Passw0rd!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private com.example.taskmanager.config.JwtProperties jwtProperties;

    /* ---------------- 权限矩阵 ---------------- */

    @Test
    void anonymousShouldGet401() throws Exception {
        mockMvc.perform(get("/admin/users"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void normalUserShouldGet403() throws Exception {
        String token = register(uniqueName());

        mockMvc.perform(get("/admin/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.ADMIN_REQUIRED));
    }

    @Test
    void adminShouldListUsersWithoutSecrets() throws Exception {
        String username = uniqueName();
        String token = register(username);
        promote(userIdOf(token));

        mockMvc.perform(get("/admin/users").param("keyword", username)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].username").value(username))
                .andExpect(content().string(not(containsString("passwordHash"))))
                .andExpect(content().string(not(containsString("recoveryCodeHash"))));
    }

    @Test
    void taskCountShouldBeCorrectAndZeroFilled() throws Exception {
        String adminName = uniqueName();
        String adminToken = register(adminName);
        promote(userIdOf(adminToken));

        String worker = uniqueName();
        String workerToken = register(worker);
        createTask(workerToken, "任务一");
        createTask(workerToken, "任务二");

        String body = mockMvc.perform(get("/admin/users").param("keyword", worker)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        assertEquals(2, ((Number) JsonPath.read(body, "$.data.list[0].taskCount")).intValue());

        String emptyUser = uniqueName();
        register(emptyUser);
        String emptyBody = mockMvc.perform(get("/admin/users").param("keyword", emptyUser)
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        assertEquals(0, ((Number) JsonPath.read(emptyBody, "$.data.list[0].taskCount")).intValue(),
                "零任务不能是 null");
    }

    /* ---------------- 边界 ---------------- */

    @Test
    void cannotDisableSelf() throws Exception {
        String adminName = uniqueName();
        String token = register(adminName);
        long adminId = userIdOf(token);
        promote(adminId);

        mockMvc.perform(put("/admin/users/" + adminId + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":0}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.ADMIN_SELF_ACTION));
    }

    @Test
    void cannotResetOwnPassword() throws Exception {
        String adminName = uniqueName();
        String token = register(adminName);
        long adminId = userIdOf(token);
        promote(adminId);

        mockMvc.perform(post("/admin/users/" + adminId + "/reset-password")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.ADMIN_SELF_ACTION));
    }

    @Test
    void cannotResetOwnRecoveryCode() throws Exception {
        String adminName = uniqueName();
        String token = register(adminName);
        long adminId = userIdOf(token);
        promote(adminId);

        // 用户给自己换码要验密码，后台给自己换却不验就是绕道，所以这里也要拦
        mockMvc.perform(post("/admin/users/" + adminId + "/reset-recovery-code")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.ADMIN_SELF_ACTION));
    }

    @Test
    void adminCanResetOtherUsersRecoveryCode() throws Exception {
        String adminName = uniqueName();
        String adminToken = register(adminName);
        promote(userIdOf(adminToken));

        String target = uniqueName();
        long targetId = userIdOf(register(target));

        MvcResult result = mockMvc.perform(post("/admin/users/" + targetId + "/reset-recovery-code")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
        String code = body(result, "$.data.recoveryCode");
        assertNotNull(code);

        // 新码能用：拿它去匿名重置一次密码
        mockMvc.perform(post("/auth/recovery/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + target + "\",\"recoveryCode\":\"" + code
                                + "\",\"newPassword\":\"AnotherPass1\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    @Test
    void disablingUserShouldKillTheirSessions() throws Exception {
        String adminName = uniqueName();
        String adminToken = register(adminName);
        promote(userIdOf(adminToken));

        String victimToken = register(uniqueName());
        long victimId = userIdOf(victimToken);

        mockMvc.perform(put("/admin/users/" + victimId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":0}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + victimToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disablingUserShouldRevokeRefreshChain() throws Exception {
        String adminName = uniqueName();
        String adminToken = register(adminName);
        promote(userIdOf(adminToken));

        MvcResult registration = registerRaw(uniqueName());
        long victimId = userIdOf(body(registration, "$.data.token"));
        jakarta.servlet.http.Cookie refreshCookie = registration.getResponse()
                .getCookie(jwtProperties.getRefresh().getCookieName());
        assertNotNull(refreshCookie, "注册响应应该种 refresh Cookie");

        // 禁用（此时 refresh 本来就会被 status 检查拦住，测不出链路有没有撤）
        mockMvc.perform(put("/admin/users/" + victimId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":0}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        // 再启用：如果禁用时没撤 refresh 链，这张旧 Cookie 现在还能换出新 token，
        // 等于「重新启用之后不用重新登录」。这里必须 30014。
        mockMvc.perform(put("/admin/users/" + victimId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":1}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        mockMvc.perform(post("/auth/refresh").cookie(refreshCookie))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_SESSION_REVOKED));
    }

    @Test
    void unknownTargetShouldReturnUserNotFound() throws Exception {
        String adminName = uniqueName();
        String adminToken = register(adminName);
        promote(userIdOf(adminToken));

        mockMvc.perform(post("/admin/users/999999999/reset-password")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.USER_NOT_FOUND));
    }

    @Test
    void resetPasswordShouldForceChangeAndReturnTempPassword() throws Exception {
        String adminName = uniqueName();
        String adminToken = register(adminName);
        promote(userIdOf(adminToken));

        String target = uniqueName();
        String targetToken = register(target);
        long targetId = userIdOf(targetToken);

        MvcResult result = mockMvc.perform(post("/admin/users/" + targetId + "/reset-password")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
        String tempPassword = JsonPath.read(result.getResponse().getContentAsString(),
                "$.data.tempPassword");
        assertNotNull(tempPassword);
        assertTrue(tempPassword.length() >= 8);

        // 旧 token 被版本号顶掉
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + targetToken))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TOKEN_STALE));

        // 临时密码能登录，且标记必须为 true
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + target + "\",\"password\":\"" + tempPassword + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.mustChangePassword").value(true));
    }

    /* ---------------- 工具方法 ---------------- */

    private String uniqueName() {
        return "ad" + Math.abs(System.nanoTime() % 100_000_000L) + (int) (Math.random() * 9);
    }

    private String register(String username) throws Exception {
        return body(registerRaw(username), "$.data.token");
    }

    private MvcResult registerRaw(String username) throws Exception {
        return mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
    }

    private String body(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }

    private long userIdOf(String token) throws Exception {
        String body = mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(body, "$.data.id");
        return id.longValue();
    }

    private void promote(long userId) {
        sysUserMapper.updateRole(userId, Constants.UserRole.ADMIN);
    }

    private void createTask(String token, String title) throws Exception {
        mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }
}
