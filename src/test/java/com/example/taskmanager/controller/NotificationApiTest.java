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

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 通知接口：列表、未读数、已读、越权、注销清理
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + NotificationApiTest.TEST_SECRET)
class NotificationApiTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.example.taskmanager.service.NotificationService notificationService;

    @Test
    void cleanupShouldDeleteNotificationsOlderThan90DaysIncludingUnread() {
        long adminId = jdbcTemplate.queryForObject(
                "SELECT id FROM sys_user WHERE username = 'admin'", Long.class);
        long oldUnread = insertNotificationAt(adminId, "91 天前未读", LocalDateTime.now().minusDays(91));
        long recent = insertNotificationAt(adminId, "刚发的", LocalDateTime.now());

        int deleted = notificationService.cleanupExpired(1000);

        // 未读也照删：90 天是硬上限，没人点开也不能永生
        assertEquals(0, countById(oldUnread));
        assertEquals(1, countById(recent));
        assertTrue(deleted >= 1);
    }

    @Test
    void unreadCountShouldOnlyCountUnread() throws Exception {
        String token = login();
        long userId = userIdOf(token);
        clearNotifications(userId);
        insertNotification(userId, "提醒一", null);
        insertNotification(userId, "提醒二", LocalDateTime.now());

        mockMvc.perform(get("/notifications/unread-count")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.count").value(1));
    }

    @Test
    void listShouldReturnNewestFirstAndRespectUnreadOnly() throws Exception {
        String token = login();
        long userId = userIdOf(token);
        clearNotifications(userId);
        insertNotificationAt(userId, "旧的", LocalDateTime.now().minusHours(2), LocalDateTime.now());
        insertNotificationAt(userId, "新的", LocalDateTime.now(), null);

        mockMvc.perform(get("/notifications").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.list[0].content").value("新的"))
                .andExpect(jsonPath("$.data.list[1].content").value("旧的"));

        mockMvc.perform(get("/notifications").param("unreadOnly", "true")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.list.length()").value(1));
    }

    @Test
    void markReadShouldBeIdempotent() throws Exception {
        String token = login();
        long userId = userIdOf(token);
        long id = insertNotification(userId, "点开我", null);

        readNotification(token, id).andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        LocalDateTime first = readAtOf(id);

        // 再点一次：仍然成功，但 read_at 不变
        readNotification(token, id).andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        assertEquals(first, readAtOf(id));
        assertNotNull(first);
    }

    @Test
    void listWithoutTokenShouldBeRejected() throws Exception {
        mockMvc.perform(get("/notifications"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void markReadOnOthersNotificationShouldFail() throws Exception {
        long adminId = jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = 'admin'",
                Long.class);
        long id = insertNotification(adminId, "别人的", null);

        String token = registerAndLogin();
        readNotification(token, id)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.NOT_FOUND));
    }

    @Test
    void readAllShouldClearUnread() throws Exception {
        String token = login();
        long userId = userIdOf(token);
        clearNotifications(userId);
        insertNotification(userId, "一", null);
        insertNotification(userId, "二", null);

        mockMvc.perform(post("/notifications/read-all")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        mockMvc.perform(get("/notifications/unread-count")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.count").value(0));
    }

    @Test
    void deleteAccountShouldClearNotifications() throws Exception {
        String username = "notif_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String token = register(username);
        long userId = userIdOf(token);
        insertNotification(userId, "注销前的通知", null);

        mockMvc.perform(delete("/auth/account")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"abc12345\",\"username\":\"" + username + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertEquals(0, countByUser(userId), "注销账号必须把通知一起清掉");
    }

    /* ---------------- 工具 ---------------- */

    private String login() throws Exception {
        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }

    private String registerAndLogin() throws Exception {
        String username = "notif_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        return register(username);
    }

    private String register(String username) throws Exception {
        String response = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"abc12345\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }

    private long userIdOf(String token) throws Exception {
        String response = mockMvc.perform(get("/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(response, "$.data.id");
        return id.longValue();
    }

    private long insertNotification(long userId, String content, LocalDateTime readAt) {
        return insertNotificationAt(userId, content, LocalDateTime.now(), readAt);
    }

    private long insertNotificationAt(long userId, String content, LocalDateTime createdAt) {
        return insertNotificationAt(userId, content, createdAt, null);
    }

    private long insertNotificationAt(long userId, String content,
                                      LocalDateTime createdAt, LocalDateTime readAt) {
        String dedup = "test:" + UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO notification "
                        + "(user_id, task_id, type, title, content, dedup_key, read_at, created_at) "
                        + "VALUES (?, NULL, 'TASK_REMIND', '任务提醒', ?, ?, ?, ?)",
                userId, content, dedup, readAt, createdAt);
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM notification", Long.class);
    }

    private int countById(long id) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notification WHERE id = ?",
                Integer.class, id);
    }

    /** 开发库里可能留着真机验证产生的通知，断言前先清干净，别让测试依赖残留数据 */
    private void clearNotifications(long userId) {
        jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", userId);
    }

    private ResultActions readNotification(String token, long id) throws Exception {
        return mockMvc.perform(post("/notifications/" + id + "/read")
                .header("Authorization", "Bearer " + token));
    }

    private LocalDateTime readAtOf(long id) {
        return jdbcTemplate.queryForObject("SELECT read_at FROM notification WHERE id = ?",
                LocalDateTime.class, id);
    }

    private int countByUser(long userId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notification WHERE user_id = ?",
                Integer.class, userId);
    }
}
