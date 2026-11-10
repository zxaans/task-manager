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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 分桶规则
 *
 * 循环任务按「本期是否完成」分到待办/进行中/已完成，一次性任务按 status。
 * 重点盯两件事：跨任务窗口碰撞不能误判，分页总数必须和列表同源。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + TaskBucketTest.TEST_SECRET)
class TaskBucketTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void completedRepeatShouldLeaveTodoAndAppearInDone() throws Exception {
        String token = login();
        long id = createRepeat(token, "每周复盘", 7, PeriodCalculator.today());

        complete(token, id);

        assertListContains(token, 0, id, false);
        assertListContains(token, 2, id, true);
    }

    @Test
    void crossTaskWindowCollisionShouldNotMarkCompleted() throws Exception {
        String token = login();
        LocalDate today = PeriodCalculator.today();
        long userId = userIdOf(token);

        // A：每周，锚点 today-14 → 当前窗口是 today
        long taskA = createRepeat(token, "任务A", 7, today.minusDays(14));
        // A 上周（today-7）完成过，留下历史记录
        jdbcTemplate.update("INSERT INTO task_completion "
                + "(task_id, user_id, period_start_date, completed_at) VALUES (?, ?, ?, NOW(3))",
                taskA, userId, today.minusDays(7));

        // B：每两周，锚点 today-7 → 当前窗口正好是 today-7（撞上 A 的历史窗口）
        long taskB = createRepeat(token, "任务B", 14, today.minusDays(7));

        // 只取 task_id 的叉积写法会把 A 判成本期完成；正确实现必须按窗口配对
        assertListContains(token, 2, taskA, false);
        assertListContains(token, 2, taskB, false);
        assertListContains(token, 0, taskA, true);
        assertListContains(token, 0, taskB, true);
    }

    @Test
    void manuallyDoingAfterCompleteShouldStayDoneNotDoing() throws Exception {
        String token = login();
        long id = createRepeat(token, "完成后再置进行中", 7, PeriodCalculator.today());

        complete(token, id);
        // 完成会把 status 收回 0；用户也能手动再置 1
        mockMvc.perform(put("/tasks/" + id + "/status").param("status", "1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        // 真正挡住它进「进行中」的是 NOT IN 过滤，不是 status
        assertListContains(token, 1, id, false);
        assertListContains(token, 2, id, true);
    }

    @Test
    void notStartedRepeatShouldSitInTodo() throws Exception {
        String token = login();
        long id = createRepeat(token, "下个月开始", 7, PeriodCalculator.today().plusDays(30));

        assertListContains(token, 0, id, true);
        assertListContains(token, 2, id, false);
    }

    @Test
    void paginationTotalShouldMatchFilteredList() throws Exception {
        String token = login();
        for (int i = 0; i < 5; i++) {
            long id = createRepeat(token, "循环" + i, 7, PeriodCalculator.today());
            complete(token, id);
        }
        createRepeat(token, "没做的那条", 7, PeriodCalculator.today());

        String response = mockMvc.perform(get("/tasks").param("status", "0")
                        .param("pageSize", "100")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();

        Number total = JsonPath.read(response, "$.data.total");
        List<Object> list = JsonPath.read(response, "$.data.list");
        // 5 条已完成的循环不进待办，只剩没做的那条和 admin 原有的待办
        org.junit.jupiter.api.Assertions.assertEquals(total.intValue(), list.size(),
                "总数必须和本页列表同源");
        org.junit.jupiter.api.Assertions.assertTrue(total.intValue() >= 1);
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

    private long userIdOf(String token) throws Exception {
        String response = mockMvc.perform(get("/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(response, "$.data.id");
        return id.longValue();
    }

    private long createRepeat(String token, String title, int interval, LocalDate anchor) throws Exception {
        ResultActions actions = mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\",\"repeatIntervalDays\":" + interval
                                + ",\"repeatAnchorDate\":\"" + anchor + "\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        Number id = JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
    }

    private void complete(String token, long id) throws Exception {
        mockMvc.perform(put("/tasks/" + id + "/status").param("status", "2")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    private void assertListContains(String token, int status, long id, boolean expected) throws Exception {
        String response = mockMvc.perform(get("/tasks")
                        .param("status", String.valueOf(status)).param("pageSize", "100")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();

        // JsonPath 把数字读成 Integer，直接和 long 比 matcher 会比出类型差异，这里手动转一下
        List<Number> ids = JsonPath.read(response, "$.data.list[*].id");
        boolean contains = ids.stream().anyMatch(n -> n.longValue() == id);
        org.junit.jupiter.api.Assertions.assertEquals(expected, contains,
                "任务 " + id + " 在 status=" + status + " 视图里的存在性不符合预期");
    }
}
