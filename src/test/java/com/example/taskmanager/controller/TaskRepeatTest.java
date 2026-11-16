package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.mapper.TaskCompletionMapper;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 周期任务：创建、打卡、撤销、派生字段
 *
 * 窗口全部按"今天"往前推，不写死日期：这套用例要能一直跑下去，
 * 写死锚点的话过几个月再跑就要重算期望值。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + TaskRepeatTest.TEST_SECRET)
class TaskRepeatTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    private static final int WEEK = 7;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TaskCompletionMapper taskCompletionMapper;

    /* ---------------- 创建 ---------------- */

    @Test
    void createRepeatTaskShouldExposeCurrentWindow() throws Exception {
        String token = login();
        LocalDate today = PeriodCalculator.today();

        createTaskRaw(token, "{\"title\":\"每周复盘\",\"repeatIntervalDays\":7,\"repeatAnchorDate\":\"" + today + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.repeatIntervalDays").value(WEEK))
                .andExpect(jsonPath("$.data.repeatAnchorDate").value(today.toString()))
                .andExpect(jsonPath("$.data.periodStartDate").value(today.toString()))
                .andExpect(jsonPath("$.data.notStarted").value(false))
                .andExpect(jsonPath("$.data.completedThisPeriod").value(false))
                .andExpect(jsonPath("$.data.nextResetAt").value(today.plusDays(WEEK) + "T00:00:00"));
    }

    @Test
    void createWithOnlyIntervalShouldFail() throws Exception {
        createTaskRaw(login(), "{\"title\":\"只有天数\",\"repeatIntervalDays\":7}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void createWithOnlyAnchorShouldFail() throws Exception {
        createTaskRaw(login(), "{\"title\":\"只有锚点\",\"repeatAnchorDate\":\"2026-11-02\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void createWithIntervalOutOfRangeShouldFail() throws Exception {
        createTaskRaw(login(), "{\"title\":\"366天\",\"repeatIntervalDays\":366,\"repeatAnchorDate\":\"2026-11-02\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void futureAnchorShouldMarkNotStarted() throws Exception {
        String token = login();
        LocalDate future = PeriodCalculator.today().plusDays(30);

        createTaskRaw(token, "{\"title\":\"下个月才开始\",\"repeatIntervalDays\":7,\"repeatAnchorDate\":\"" + future + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.notStarted").value(true))
                .andExpect(jsonPath("$.data.periodStartDate").value(nullValue()))
                .andExpect(jsonPath("$.data.nextResetAt").value(nullValue()))
                .andExpect(jsonPath("$.data.startsAt").value(future + "T00:00:00"))
                .andExpect(jsonPath("$.data.completedThisPeriod").value(false));
    }

    /* ---------------- 打卡 ---------------- */

    @Test
    void completeShouldWriteRecordAndKeepStatusTodo() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "每周复盘");

        complete(token, id)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.status").value(Constants.TaskStatus.TODO))
                .andExpect(jsonPath("$.data.completedThisPeriod").value(true));

        // 分桶后：本期完成的循环任务不在待办里，但会出现在已完成里，status 仍然不动
        mockMvc.perform(get("/tasks").param("status", "0").param("pageSize", "100")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.list[?(@.id == " + id + ")]").isEmpty());

        mockMvc.perform(get("/tasks").param("status", "2").param("pageSize", "100")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.list[?(@.id == " + id + ")]").isNotEmpty());
    }

    @Test
    void completeTwiceShouldBeIdempotent() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "每周复盘");

        complete(token, id).andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        complete(token, id)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.completedThisPeriod").value(true));
    }

    @Test
    void completeFromDoingShouldReturnToTodo() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "每周复盘");

        mockMvc.perform(put("/tasks/" + id + "/status").param("status", "1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        complete(token, id)
                .andExpect(jsonPath("$.data.status").value(Constants.TaskStatus.TODO))
                .andExpect(jsonPath("$.data.completedThisPeriod").value(true));
    }

    @Test
    void completeBeforeAnchorShouldFail() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "未来任务", PeriodCalculator.today().plusDays(30));

        complete(token, id)
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    /* ---------------- 撤销 ---------------- */

    @Test
    void undoShouldRemoveCompletion() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "每周复盘");
        complete(token, id);

        undo(token, id).andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        mockMvc.perform(get("/tasks/" + id).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.completedThisPeriod").value(false));
    }

    @Test
    void undoWithoutRecordShouldStillSucceed() throws Exception {
        long id = createRepeatTask(login(), "每周复盘");
        undo(login(), id).andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    @Test
    void undoOnOneOffTaskShouldFail() throws Exception {
        String token = login();
        long id = createPlainTask(token, "一次性任务");

        undo(token, id).andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void undoWithOffGridDateShouldFail() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "每周复盘");
        String offGrid = PeriodCalculator.today().minusDays(1).toString();

        mockMvc.perform(delete("/tasks/" + id + "/completion").param("periodStartDate", offGrid)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void undoPreviousWindowShouldSucceed() throws Exception {
        String token = login();
        LocalDate anchor = PeriodCalculator.today().minusDays(WEEK * 2L);
        long id = createRepeatTask(token, "跨窗撤销", anchor);

        // 上一期的起点在网格上，且早于当前窗口：允许订正
        mockMvc.perform(delete("/tasks/" + id + "/completion").param("periodStartDate", anchor.toString())
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    /* ---------------- 修改与试算 ---------------- */

    @Test
    void clearRepeatShouldTurnTaskBackToOneOff() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "每周复盘");

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clearRepeat\":true}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.repeatIntervalDays").value(nullValue()))
                .andExpect(jsonPath("$.data.periodStartDate").value(nullValue()));
    }

    @Test
    void clearRepeatTogetherWithRepeatFieldsShouldFail() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "每周复盘");

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clearRepeat\":true,\"repeatIntervalDays\":3,\"repeatAnchorDate\":\"2026-11-01\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void updateWithOnlyAnchorShouldFail() throws Exception {
        String token = login();
        long id = createPlainTask(token, "一次性任务");

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repeatAnchorDate\":\"2026-11-02\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void editingStatusToDoneShouldFail() throws Exception {
        String token = login();
        long id = createPlainTask(token, "一次性任务");

        mockMvc.perform(put("/tasks/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":2}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void listShouldCarryCompletionState() throws Exception {
        String token = login();
        long id = createRepeatTask(token, "每周复盘");
        complete(token, id);

        String body = mockMvc.perform(get("/tasks").param("pageSize", "100")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();

        // 整页里找出刚建的那条，直接看派生字段
        java.util.List<java.util.Map<String, Object>> list = JsonPath.read(body, "$.data.list");
        java.util.Map<String, Object> target = list.stream()
                .filter(item -> String.valueOf(id).equals(String.valueOf(item.get("id"))))
                .findFirst()
                .orElseThrow(() -> new AssertionError("列表里没有刚创建的任务: " + id));
        assertEquals(Boolean.TRUE, target.get("completedThisPeriod"));
    }

    @Test
    void previewShouldReturnWindow() throws Exception {
        mockMvc.perform(get("/tasks/period-preview")
                        .param("anchor", "2026-11-02").param("interval", "7")
                        .header("Authorization", "Bearer " + login()))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.periodStartDate").isNotEmpty())
                .andExpect(jsonPath("$.data.notStarted").value(false))
                .andExpect(jsonPath("$.data.nextResetAt").isNotEmpty());
    }

    @Test
    void previewWithBadIntervalShouldFail() throws Exception {
        mockMvc.perform(get("/tasks/period-preview")
                        .param("anchor", "2026-11-02").param("interval", "0")
                        .header("Authorization", "Bearer " + login()))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    /**
     * countByTaskAndPeriod 的 user_id 条件不能只靠编译保证
     *
     * 这条 SQL 是唯一一处「task_completion 按用户过滤」的地方：少了 user_id，
     * A 的完成记录会被 B 的同一 task_id 读到——历史 ID 复用时尤其要命。
     * 直接照着真实数据换一个 userId 查同一 task，断言查不到。
     */
    @Test
    void completionCountShouldNotLeakAcrossUsers() throws Exception {
        String adminToken = login();
        long adminId = userIdOf(adminToken);
        long taskId = createRepeatTask(adminToken, "每周复盘");
        complete(adminToken, taskId);

        String otherToken = register("x" + Math.abs(System.nanoTime() % 100_000_000L));
        long otherId = userIdOf(otherToken);
        assertNotEquals(adminId, otherId);

        LocalDate periodStart = PeriodCalculator.today();
        assertEquals(1, taskCompletionMapper.countByTaskAndPeriod(taskId, adminId, periodStart),
                "本人本期完成记录应该查得到");
        assertEquals(0, taskCompletionMapper.countByTaskAndPeriod(taskId, otherId, periodStart),
                "换一个 userId 查同一任务必须为 0，否则 user_id 条件没生效");
    }

    /* ---------------- 工具方法 ---------------- */

    private String login() throws Exception {
        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }

    private long createRepeatTask(String token, String title) throws Exception {
        return createRepeatTask(token, title, PeriodCalculator.today());
    }

    private long createRepeatTask(String token, String title, LocalDate anchor) throws Exception {
        return idOf(createTaskRaw(token,
                "{\"title\":\"" + title + "\",\"repeatIntervalDays\":7,\"repeatAnchorDate\":\"" + anchor + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS)));
    }

    private long createPlainTask(String token, String title) throws Exception {
        return idOf(createTaskRaw(token, "{\"title\":\"" + title + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS)));
    }

    private ResultActions createTaskRaw(String token, String body) throws Exception {
        return mockMvc.perform(post("/tasks")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private long idOf(ResultActions actions) throws Exception {
        Number id = JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
    }

    /** 注册一个临时用户并拿 token，用来验证跨用户隔离 */
    private String register(String username) throws Exception {
        String body = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Passw0rd!2026\"}"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.token");
    }

    private long userIdOf(String token) throws Exception {
        String body = mockMvc.perform(get("/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(body, "$.data.id");
        return id.longValue();
    }

    private ResultActions complete(String token, long id) throws Exception {
        return mockMvc.perform(put("/tasks/" + id + "/status").param("status", "2")
                .header("Authorization", "Bearer " + token));
    }

    private ResultActions undo(String token, long id) throws Exception {
        return mockMvc.perform(delete("/tasks/" + id + "/completion")
                .header("Authorization", "Bearer " + token));
    }
}
