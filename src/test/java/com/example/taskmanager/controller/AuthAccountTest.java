package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 改密码与注销账号的接口测试
 *
 * 每个用例自己注册一个临时账号，不动 admin 的数据：
 * 改密码会把 token_version +1、删账号会连任务一起删，拿 admin 试容易把环境搞脏。
 * 类上加 @Transactional，用例结束自动回滚，数据库不留痕。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + AuthAccountTest.TEST_SECRET)
class AuthAccountTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    private static final String PWD_USER = "pwdcase01";
    private static final String PWD_OLD = "oldpass123";
    private static final String PWD_NEW = "newpass456";

    private static final String DEL_USER = "delcase01";
    private static final String DEL_PWD = "delpass123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /* ---------------- 改密码 ---------------- */

    @Test
    void changePasswordWithWrongOldPasswordShouldFail() throws Exception {
        String token = register(PWD_USER, PWD_OLD);

        changePassword(token, "not-the-password", PWD_NEW)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PASSWORD_WRONG));

        // 密码没变，旧 token 还得能用
        getMe(token).andExpect(status().isOk());
    }

    @Test
    void changePasswordWithSamePasswordShouldFail() throws Exception {
        String token = register(PWD_USER, PWD_OLD);

        changePassword(token, PWD_OLD, PWD_OLD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PASSWORD_SAME));
    }

    @Test
    void changePasswordWithTooShortNewPasswordShouldFail() throws Exception {
        String token = register(PWD_USER, PWD_OLD);

        changePassword(token, PWD_OLD, "12345")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void changePasswordShouldInvalidateOldTokenAndIssueNewOne() throws Exception {
        String oldToken = register(PWD_USER, PWD_OLD);

        // 换密码，拿回一张新 token
        String newToken = JsonPath.read(
                changePassword(oldToken, PWD_OLD, PWD_NEW)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                        .andReturn().getResponse().getContentAsString(),
                "$.data.token");

        // 旧 token 因为 token_version 对不上，直接被过滤器拒绝
        getMe(oldToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TOKEN_STALE));

        // 新 token 正常
        getMe(newToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(PWD_USER));

        // 旧密码登不进来，新密码可以
        login(PWD_USER, PWD_OLD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.LOGIN_FAILED));

        login(PWD_USER, PWD_NEW)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    /* ---------------- 注销账号 ---------------- */

    @Test
    void deleteAccountWithWrongPasswordShouldFail() throws Exception {
        String token = register(DEL_USER, DEL_PWD);

        deleteAccount(token, "not-the-password", DEL_USER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PASSWORD_WRONG));

        // 没删掉，还能正常访问
        getMe(token).andExpect(status().isOk());
    }

    @Test
    void deleteAccountWithWrongUsernameShouldFail() throws Exception {
        String token = register(DEL_USER, DEL_PWD);

        deleteAccount(token, DEL_PWD, "someoneelse")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.ACCOUNT_CONFIRM_MISMATCH));

        getMe(token).andExpect(status().isOk());
    }

    @Test
    void deleteAccountWithBlankPasswordShouldFail() throws Exception {
        String token = register(DEL_USER, DEL_PWD);

        deleteAccount(token, "", DEL_USER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void deleteAccountShouldRemoveUserAndOwnTasks() throws Exception {
        String token = register(DEL_USER, DEL_PWD);
        long userId = userIdOf(token);

        // 名下放一条任务，确认注销时被一起清掉
        createTask(token, "注销前的任务");

        deleteAccount(token, DEL_PWD, DEL_USER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        // 账号没了，手里的 token 再怎么合法也过不了过滤器。
        // 注销时顺手把 jti 写进黑名单，所以这里先命中 TOKEN_REVOKED；
        // 万一 Redis 当时不可用，还有下面那条"用户查不到"的兜底。
        mockMvc.perform(get("/tasks").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TOKEN_REVOKED));

        assertEquals(0, count("SELECT COUNT(*) FROM sys_user WHERE id = ?", userId));
        assertEquals(0, count("SELECT COUNT(*) FROM task WHERE user_id = ?", userId));
    }

    /**
     * 兜底路径：黑名单没写成功（比如注销时 Redis 挂了），
     * 过滤器也要因为"查不到用户"而拒绝，不能让已删账号的 token 继续用。
     */
    @Test
    void tokenOfDeletedUserShouldBeRejectedWithoutBlacklist() throws Exception {
        String token = register(DEL_USER, DEL_PWD);

        // 这里故意用 JDBC 取 id，不走 /auth/me：
        // MyBatis 一级缓存绑在同一个事务的 SqlSession 上，先查一次 selectById，
        // 后面过滤器再查同一个 id 就会拿到缓存，测不出"用户已删"。
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM sys_user WHERE username = ?", Long.class, DEL_USER);

        jdbcTemplate.update("DELETE FROM task WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM sys_user WHERE id = ?", userId);

        mockMvc.perform(get("/tasks").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.UNAUTHORIZED));
    }

    /* ---------------- 工具方法 ---------------- */

    private String register(String username, String password) throws Exception {
        String response = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions changePassword(String token, String oldPassword, String newPassword) throws Exception {
        return mockMvc.perform(put("/auth/password")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"oldPassword\":\"" + oldPassword + "\",\"newPassword\":\"" + newPassword + "\"}"));
    }

    private ResultActions deleteAccount(String token, String password, String username) throws Exception {
        return mockMvc.perform(delete("/auth/account")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"" + password + "\",\"username\":\"" + username + "\"}"));
    }

    private ResultActions getMe(String token) throws Exception {
        return mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token));
    }

    private long userIdOf(String token) throws Exception {
        String response = getMe(token).andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(response, "$.data.id");
        return id.longValue();
    }

    private void createTask(String token, String title) throws Exception {
        mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    private int count(String sql, long id) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, id);
        return result == null ? 0 : result;
    }
}
