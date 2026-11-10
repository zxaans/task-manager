package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.example.taskmanager.util.PeriodCalculator;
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

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 统计口径与心跳
 *
 * 用新注册的账号隔离，不碰 admin 的历史数据。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + TaskStatisticsTest.TEST_SECRET)
class TaskStatisticsTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void emptyUserShouldGetZeros() throws Exception {
        String token = register();

        mockMvc.perform(get("/tasks/statistics").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.todo").value(0))
                .andExpect(jsonPath("$.data.doing").value(0))
                .andExpect(jsonPath("$.data.doneTotal").value(0))
                .andExpect(jsonPath("$.data.completionRate").value(0.0))
                .andExpect(jsonPath("$.data.nextResetAt").value(nullValue()));
    }

    @Test
    void statisticsShouldMatchBucketRules() throws Exception {
        String token = register();
        LocalDate today = PeriodCalculator.today();

        createPlain(token, "一次性待办", null);
        createPlain(token, "一次性进行中", "1");
        long doneOneOff = createPlain(token, "一次性完成", null);
        moveStatus(token, doneOneOff, "1");
        moveStatus(token, doneOneOff, "2");

        long repeatDone = createRepeat(token, "循环完成", today);
        complete(token, repeatDone);
        createRepeat(token, "循环未完成", today);

        mockMvc.perform(get("/tasks/statistics").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                // 待办：1 条一次性 + 1 条循环未完成
                .andExpect(jsonPath("$.data.todo").value(2))
                .andExpect(jsonPath("$.data.doing").value(1))
                // 已完成：1 条一次性 + 1 条循环本期
                .andExpect(jsonPath("$.data.doneTotal").value(2))
                .andExpect(jsonPath("$.data.oneOffDone").value(1))
                .andExpect(jsonPath("$.data.repeatDoneThisPeriod").value(1))
                // 2 / (2+1+2) = 0.4
                .andExpect(jsonPath("$.data.completionRate").value(0.4));
    }

    @Test
    void heartbeatShouldPickEarliestFutureWindow() throws Exception {
        String token = register();
        LocalDate today = PeriodCalculator.today();

        // 锚点 today → 下次重置 today+7
        createRepeat(token, "每周", today);
        // 锚点 today-3 → 当前窗口 today-3，下次重置 today+4，更早
        createRepeat(token, "早三天", today.minusDays(3));
        // 未开始，锚点 today+2：心跳要用 startsAt，比 today+4 更早
        createRepeat(token, "还没开始", today.plusDays(2));

        mockMvc.perform(get("/tasks/statistics").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.nextResetAt").value(today.plusDays(2) + "T00:00:00"));
    }

    /* ---------------- 工具 ---------------- */

    private String register() throws Exception {
        String username = "stat_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String response = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"abc12345\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }

    private long createPlain(String token, String title, String status) throws Exception {
        // 创建接口不接受 status，这里只用于区分标题；状态后续用接口流转
        String body = "{\"title\":\"" + title + "\"}";
        String response = mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(response, "$.data.id")).longValue();
        if ("1".equals(status)) {
            moveStatus(token, id, "1");
        }
        return id;
    }

    private long createRepeat(String token, String title, LocalDate anchor) throws Exception {
        String response = mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\",\"repeatIntervalDays\":7,"
                                + "\"repeatAnchorDate\":\"" + anchor + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(response, "$.data.id")).longValue();
    }

    private void moveStatus(String token, long id, String status) throws Exception {
        mockMvc.perform(put("/tasks/" + id + "/status").param("status", status)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    private void complete(String token, long id) throws Exception {
        mockMvc.perform(put("/tasks/" + id + "/status").param("status", "2")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }
}
