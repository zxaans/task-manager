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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 删除任务的接口测试
 *
 * 规则：验密跟优先级走，不跟状态走。
 * 低/中：任何状态都只做二次确认，后端不读密码；传了密码也忽略。
 * 高：任何状态都要登录密码，空密码 10001、错密码 30007、对密码才删。
 * 这里把 3×3 矩阵和密码分支都覆盖掉，免得以后有人"顺手简化"把规则改回去。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + TaskDeleteTest.TEST_SECRET)
class TaskDeleteTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    private static final int LOW = 0;
    private static final int MEDIUM = 1;
    private static final int HIGH = 2;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void lowPriorityTaskIsDeletableWithoutPasswordInAnyStatus() throws Exception {
        String token = login();
        for (int status : new int[]{0, 1, 2}) {
            long id = createTask(token, "低优先级-" + status, LOW);
            moveTo(token, id, status);

            deleteTask(token, id, null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

            assertTaskGone(token, id);
        }
    }

    @Test
    void mediumPriorityTaskIsDeletableWithoutPasswordInAnyStatus() throws Exception {
        String token = login();
        for (int status : new int[]{0, 1, 2}) {
            long id = createTask(token, "中优先级-" + status, MEDIUM);
            moveTo(token, id, status);

            deleteTask(token, id, null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

            assertTaskGone(token, id);
        }
    }

    @Test
    void lowAndMediumPriorityIgnorePasswordEvenWhenWrong() throws Exception {
        String token = login();

        long low = createTask(token, "低优先级带错密码", LOW);
        moveTo(token, low, 2);
        deleteTask(token, low, "wrong-password")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        assertTaskGone(token, low);

        long medium = createTask(token, "中优先级带错密码", MEDIUM);
        moveTo(token, medium, 2);
        deleteTask(token, medium, "wrong-password")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        assertTaskGone(token, medium);
    }

    @Test
    void highPriorityTaskRequiresPasswordInAnyStatus() throws Exception {
        String token = login();

        for (int status : new int[]{0, 1, 2}) {
            long noPassword = createTask(token, "高优先级空密码-" + status, HIGH);
            moveTo(token, noPassword, status);
            deleteTask(token, noPassword, null)
                    .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
            assertTaskExists(token, noPassword);

            long wrongPassword = createTask(token, "高优先级错密码-" + status, HIGH);
            moveTo(token, wrongPassword, status);
            deleteTask(token, wrongPassword, "wrong-password")
                    .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PASSWORD_WRONG));
            assertTaskExists(token, wrongPassword);

            long correctPassword = createTask(token, "高优先级对密码-" + status, HIGH);
            moveTo(token, correctPassword, status);
            deleteTask(token, correctPassword, "admin123")
                    .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
            assertTaskGone(token, correctPassword);
        }
    }

    /* ---------------- 工具方法 ---------------- */

    private String login() throws Exception {
        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }

    private long createTask(String token, String title, int priority) throws Exception {
        String response = mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\",\"priority\":" + priority + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn()
                .getResponse()
                .getContentAsString();
        Number id = JsonPath.read(response, "$.data.id");
        return id.longValue();
    }

    /**
     * 单向流转：0 → 1 → 2，与线上规则一致，不直接跳级
     */
    private void moveTo(String token, long id, int targetStatus) throws Exception {
        for (int s = 0; s < targetStatus; s++) {
            changeStatus(token, id, s + 1);
        }
    }

    private void changeStatus(String token, long id, int targetStatus) throws Exception {
        mockMvc.perform(put("/tasks/" + id + "/status")
                        .param("status", String.valueOf(targetStatus))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    /**
     * 发删除请求；password 为 null 时不带请求体，模拟前端"低/中直接删"
     */
    private org.springframework.test.web.servlet.ResultActions deleteTask(String token, long id, String password)
            throws Exception {
        var builder = delete("/tasks/" + id).header("Authorization", "Bearer " + token);
        if (password != null) {
            builder.contentType(MediaType.APPLICATION_JSON)
                    .content("{\"password\":\"" + password + "\"}");
        }
        return mockMvc.perform(builder);
    }

    private void assertTaskGone(String token, long id) throws Exception {
        findTask(token, id)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TASK_NOT_FOUND));
    }

    private void assertTaskExists(String token, long id) throws Exception {
        findTask(token, id)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    private org.springframework.test.web.servlet.ResultActions findTask(String token, long id) throws Exception {
        return mockMvc.perform(get("/tasks/" + id)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }
}
