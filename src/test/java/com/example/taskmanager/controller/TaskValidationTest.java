package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 任务入参校验
 *
 * 之前 TaskController 直接把 Task 实体当请求体，@Valid 因为没有约束注解而空转：
 * 空标题能写进去、超长标题直接 500、priority=99 也能落库。
 * 这组用例同时盯住"校验生效"和"创建时忽略客户端传的 status"。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=test-only-secret-key-0123456789abcdef")
class TaskValidationTest {

    @Autowired
    private MockMvc mockMvc;

    private String token;

    @BeforeEach
    void login() throws Exception {
        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andReturn().getResponse().getContentAsString();
        token = JsonPath.read(response, "$.data.token");
    }

    @Test
    void createRejectsBlankTitle() throws Exception {
        mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"   \"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void createIgnoresClientSuppliedStatus() throws Exception {
        // 客户端想直接建一个"已完成"任务，服务端必须按待办处理
        mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"跳过流转\",\"status\":2}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.status").value(Constants.TaskStatus.TODO));
    }

    @Test
    void updateRejectsEmptyTitle() throws Exception {
        long id = createTask();

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void updateRejectsWhitespaceOnlyTitle() throws Exception {
        long id = createTask();

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"   \"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void updateRejectsTooLongTitle() throws Exception {
        long id = createTask();
        String longTitle = "A".repeat(101);

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + longTitle + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void updateRejectsInvalidPriority() throws Exception {
        long id = createTask();

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priority\":99}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void updateWithValidFieldsStillWorks() throws Exception {
        long id = createTask();

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"改过的标题\",\"description\":\"改过的描述\",\"priority\":2}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.title").value("改过的标题"))
                .andExpect(jsonPath("$.data.priority").value(2));
    }

    /**
     * 深分页保护
     *
     * 页码不设上限时，pageNum=10000000 会让 MySQL 先扫再丢，一条请求就能把库拖住。
     * 这个项目的数据量根本用不到一万页，超过直接按参数错误拒绝。
     */
    @Test
    void listRejectsAbsurdPageNumber() throws Exception {
        mockMvc.perform(get("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .param("pageNum", "100000"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void listStillAcceptsNormalPageNumber() throws Exception {
        mockMvc.perform(get("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .param("pageNum", "1")
                        .param("pageSize", "10"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    private long createTask() throws Exception {        String response = mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"校验基线任务\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(response, "$.data.id");
        return id.longValue();
    }
}
