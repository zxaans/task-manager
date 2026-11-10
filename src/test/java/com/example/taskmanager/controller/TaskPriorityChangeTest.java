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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 改优先级的接口测试
 *
 * 规则：高优先级降成低/中要验登录密码，这跟删除高优先级任务用的是同一把锁；
 * 往上升级、低中互改、以及不动优先级的编辑都不需要密码。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + TaskPriorityChangeTest.TEST_SECRET)
class TaskPriorityChangeTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void highToLowWithoutPasswordShouldFailAndKeepPriority() throws Exception {
        String token = login();
        long id = createTask(token, "高降低空密码", 2);

        updateTask(token, id, "{\"priority\":0,\"password\":null}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));

        assertPriority(token, id, 2);
    }

    @Test
    void highToMediumWithWrongPasswordShouldFail() throws Exception {
        String token = login();
        long id = createTask(token, "高降中错密码", 2);

        updateTask(token, id, "{\"priority\":1,\"password\":\"wrong-password\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PASSWORD_WRONG));

        assertPriority(token, id, 2);
    }

    @Test
    void highToLowWithCorrectPasswordShouldSucceed() throws Exception {
        String token = login();
        long id = createTask(token, "高降低对密码", 2);

        updateTask(token, id, "{\"priority\":0,\"password\":\"admin123\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertPriority(token, id, 0);
    }

    @Test
    void lowToMediumShouldNotRequirePassword() throws Exception {
        String token = login();
        long id = createTask(token, "低升中", 0);

        updateTask(token, id, "{\"priority\":1}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertPriority(token, id, 1);
    }

    @Test
    void mediumToHighShouldNotRequirePassword() throws Exception {
        String token = login();
        long id = createTask(token, "中升高", 1);

        updateTask(token, id, "{\"priority\":2}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertPriority(token, id, 2);
    }

    @Test
    void editingTitleOnHighPriorityShouldNotRequirePassword() throws Exception {
        String token = login();
        long id = createTask(token, "高优先级只改标题", 2);

        updateTask(token, id, "{\"title\":\"换个标题\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertPriority(token, id, 2);
    }

    @Test
    void highToHighShouldNotRequirePassword() throws Exception {
        String token = login();
        long id = createTask(token, "高改高", 2);

        updateTask(token, id, "{\"priority\":2}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertPriority(token, id, 2);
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

    private ResultActions updateTask(String token, long id, String body) throws Exception {
        return mockMvc.perform(put("/tasks/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void assertPriority(String token, long id, int expected) throws Exception {
        mockMvc.perform(get("/tasks/" + id)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priority").value(expected));
    }
}
