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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 删除任务的接口测试
 *
 * 规则：任何状态都能删，但已完成的任务要再验一次登录密码。
 * 这里把四种组合都覆盖掉，免得以后有人"顺手简化"把密码校验删了。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + TaskDeleteTest.TEST_SECRET)
class TaskDeleteTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void deleteTodoTaskShouldNotRequirePassword() throws Exception {
        String token = login();
        long id = createTask(token, "待办直接删");

        deleteTask(token, id, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertTaskGone(token, id);
    }

    @Test
    void deleteDoingTaskShouldNotRequirePassword() throws Exception {
        String token = login();
        long id = createTask(token, "进行中直接删");
        changeStatus(token, id, 1);

        deleteTask(token, id, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertTaskGone(token, id);
    }

    @Test
    void deleteDoneTaskWithoutPasswordShouldFail() throws Exception {
        String token = login();
        long id = createTask(token, "已完成要密码");
        changeStatus(token, id, 1);
        changeStatus(token, id, 2);

        deleteTask(token, id, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));

        // 删失败就不能真的删掉
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/tasks/" + id)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    @Test
    void deleteDoneTaskWithWrongPasswordShouldFail() throws Exception {
        String token = login();
        long id = createTask(token, "已完成错密码");
        changeStatus(token, id, 1);
        changeStatus(token, id, 2);

        deleteTask(token, id, "wrong-password")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PASSWORD_WRONG));
    }

    @Test
    void deleteDoneTaskWithCorrectPasswordShouldSucceed() throws Exception {
        String token = login();
        long id = createTask(token, "已完成对密码");
        changeStatus(token, id, 1);
        changeStatus(token, id, 2);

        deleteTask(token, id, "admin123")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertTaskGone(token, id);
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

    private long createTask(String token, String title) throws Exception {
        String response = mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn()
                .getResponse()
                .getContentAsString();
        Number id = JsonPath.read(response, "$.data.id");
        return id.longValue();
    }

    private void changeStatus(String token, long id, int targetStatus) throws Exception {
        mockMvc.perform(put("/tasks/" + id + "/status")
                        .param("status", String.valueOf(targetStatus))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    /**
     * 发删除请求；password 为 null 时不带请求体，模拟前端"待办/进行中直接删"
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
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/tasks/" + id)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TASK_NOT_FOUND));
    }
}
