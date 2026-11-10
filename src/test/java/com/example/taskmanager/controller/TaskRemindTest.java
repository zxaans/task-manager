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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 提醒的写入、编辑与生命周期
 *
 * 时间全部相对"现在"算，不写死：这套用例要能一直跑。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + TaskRemindTest.TEST_SECRET)
class TaskRemindTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private org.mybatis.spring.SqlSessionTemplate sqlSessionTemplate;

    /* ---------------- 创建 ---------------- */

    @Test
    void createWithFutureRemindShouldSucceed() throws Exception {
        String token = login();
        LocalDateTime remindAt = LocalDateTime.now().plusHours(2).withNano(0);

        createRaw(token, "{\"title\":\"带提醒\",\"remindAt\":\"" + FMT.format(remindAt) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.remindAt").value(FMT.format(remindAt)))
                .andExpect(jsonPath("$.data.remindedAt").value(nullValue()));
    }

    @Test
    void createWithPastRemindShouldFail() throws Exception {
        createRaw(login(), "{\"title\":\"过去的时间\",\"remindAt\":\""
                + FMT.format(LocalDateTime.now().minusHours(1)) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void createRepeatWithRemindShouldFail() throws Exception {
        // 最终态是循环，提醒没有意义：直接拒，不能静默丢弃
        createRaw(login(), "{\"title\":\"循环带提醒\",\"repeatIntervalDays\":7,\"repeatAnchorDate\":\""
                + PeriodCalculator.today() + "\",\"remindAt\":\""
                + FMT.format(LocalDateTime.now().plusHours(2)) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    /* ---------------- 编辑 ---------------- */

    @Test
    void changingRemindShouldResetRemindedAtAndDropUnreadNotification() throws Exception {
        String token = login();
        long id = createWithRemind(token, "改时间");
        markReminded(id);
        insertUnreadNotification(id);

        LocalDateTime next = LocalDateTime.now().plusHours(5).withNano(0);
        updateRaw(token, id, "{\"remindAt\":\"" + FMT.format(next) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.remindAt").value(FMT.format(next)))
                .andExpect(jsonPath("$.data.remindedAt").value(nullValue()));

        assertNull(remindedAtOf(id), "改时间后 reminded_at 必须清空");
        assertEquals(0, countUnreadNotification(id), "旧未读通知应被删掉");
    }

    @Test
    void samePastRemindShouldBeKeptWithoutValidation() throws Exception {
        // P0-2：编辑回显的旧值是过去时间、且没改，不能因此卡住改标题
        String token = login();
        long id = createWithRemind(token, "改标题");
        LocalDateTime past = LocalDateTime.now().minusHours(3).withNano(0);
        jdbcTemplate.update("UPDATE task SET remind_at = ? WHERE id = ?", past, id);
        // JDBC 直改绕过了 MyBatis，同一测试事务里一级缓存还留着创建时的旧行，手动清掉
        sqlSessionTemplate.clearCache();

        updateRaw(token, id, "{\"title\":\"只改标题\",\"remindAt\":\"" + FMT.format(past) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.title").value("只改标题"));
    }

    @Test
    void clearRemindAtShouldNullBothColumnsAndDropNotification() throws Exception {
        String token = login();
        long id = createWithRemind(token, "清空提醒");
        markReminded(id);
        insertUnreadNotification(id);

        updateRaw(token, id, "{\"clearRemindAt\":true}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.remindAt").value(nullValue()))
                .andExpect(jsonPath("$.data.remindedAt").value(nullValue()));

        assertEquals(0, countUnreadNotification(id));
    }

    @Test
    void clearRemindAtAndRemindAtTogetherShouldFail() throws Exception {
        String token = login();
        long id = createWithRemind(token, "互斥");

        updateRaw(token, id, "{\"clearRemindAt\":true,\"remindAt\":\""
                + FMT.format(LocalDateTime.now().plusHours(1)) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void turningIntoRepeatWithRemindShouldFail() throws Exception {
        // D1 的核心：旧态是一次性，最终态是循环，必须按最终态拦
        String token = login();
        long id = createWithRemind(token, "转循环带提醒");

        updateRaw(token, id, "{\"repeatIntervalDays\":7,\"repeatAnchorDate\":\""
                + PeriodCalculator.today() + "\",\"remindAt\":\""
                + FMT.format(LocalDateTime.now().plusHours(2)) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void turningBackToOneOffWithRemindShouldSucceed() throws Exception {
        // 旧态是循环，最终态是一次性，提醒合法
        String token = login();
        long id = createRepeat(token, "关循环加提醒");
        LocalDateTime remindAt = LocalDateTime.now().plusHours(2).withNano(0);

        updateRaw(token, id, "{\"clearRepeat\":true,\"remindAt\":\"" + FMT.format(remindAt) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.repeatIntervalDays").value(nullValue()))
                .andExpect(jsonPath("$.data.remindAt").value(FMT.format(remindAt)));
    }

    @Test
    void settingRemindOnDoneTaskShouldFail() throws Exception {
        // 扫描查询都过滤 status <> 2，放行只会写出永远不发也永远不作废的死数据
        String token = login();
        long id = createWithRemind(token, "已完成");
        complete(token, id);

        updateRaw(token, id, "{\"remindAt\":\"" + FMT.format(LocalDateTime.now().plusHours(2)) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    /* ---------------- 生命周期 ---------------- */

    @Test
    void completingOneOffTaskShouldClearRemind() throws Exception {
        String token = login();
        long id = createWithRemind(token, "完成后清提醒");

        complete(token, id);

        assertNull(remindAtOf(id), "一次性任务完成后 remind_at 必须清空");
    }

    @Test
    void turningIntoRepeatShouldClearRemindColumns() throws Exception {
        String token = login();
        long id = createWithRemind(token, "转循环");
        markReminded(id);

        updateRaw(token, id, "{\"repeatIntervalDays\":7,\"repeatAnchorDate\":\""
                + PeriodCalculator.today() + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertNull(remindAtOf(id));
        assertNull(remindedAtOf(id));
    }

    /* ---------------- 循环提前提醒 ---------------- */

    @Test
    void createRepeatWithRemindBeforeShouldSucceed() throws Exception {
        String token = login();
        long id = createRepeatWithBefore(token, "提前一天", 1440);

        mockMvc.perform(get("/tasks/" + id).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.remindBeforeMinutes").value(1440));
    }

    @Test
    void remindBeforeOnOneOffShouldFail() throws Exception {
        createRaw(login(), "{\"title\":\"一次性带提前量\",\"remindBeforeMinutes\":60}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void remindAtOnRepeatShouldFail() throws Exception {
        createRaw(login(), "{\"title\":\"循环带绝对时间\",\"repeatIntervalDays\":7,\"repeatAnchorDate\":\""
                + PeriodCalculator.today() + "\",\"remindAt\":\""
                + FMT.format(LocalDateTime.now().plusHours(2)) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void bothRemindFieldsShouldFail() throws Exception {
        String token = login();
        long id = createRepeatWithBefore(token, "两个都给", 60);

        updateRaw(token, id, "{\"remindBeforeMinutes\":120,\"remindAt\":\""
                + FMT.format(LocalDateTime.now().plusHours(2)) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void remindBeforeLongerThanIntervalShouldFail() throws Exception {
        // 每天的任务想提前 2 天：提醒点会落进上一个窗口
        createRaw(login(), "{\"title\":\"每天提前两天\",\"repeatIntervalDays\":1,\"repeatAnchorDate\":\""
                + PeriodCalculator.today() + "\",\"remindBeforeMinutes\":2880}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void shrinkingIntervalBelowExistingRemindBeforeShouldFail() throws Exception {
        String token = login();
        long id = createRepeatWithBefore(token, "七天提前两天", 2880);

        // 区间从 7 天改成 1 天，存量 2880 越界，必须拒绝而不是静默夹取
        updateRaw(token, id, "{\"repeatIntervalDays\":1,\"repeatAnchorDate\":\""
                + PeriodCalculator.today() + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void clearRepeatShouldClearRemindBefore() throws Exception {
        String token = login();
        long id = createRepeatWithBefore(token, "转一次性", 1440);

        updateRaw(token, id, "{\"clearRepeat\":true}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.remindBeforeMinutes").value(nullValue()));

        assertNull(jdbcTemplate.queryForObject(
                "SELECT remind_before_minutes FROM task WHERE id = ?", Integer.class, id));
    }

    @Test
    void clearRemindBeforeShouldWork() throws Exception {
        String token = login();
        long id = createRepeatWithBefore(token, "清空提前量", 1440);

        updateRaw(token, id, "{\"clearRemindBefore\":true}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.remindBeforeMinutes").value(nullValue()));
    }

    private long createRepeatWithBefore(String token, String title, int minutes) throws Exception {
        ResultActions actions = createRaw(token, "{\"title\":\"" + title
                + "\",\"repeatIntervalDays\":7,\"repeatAnchorDate\":\"" + PeriodCalculator.today()
                + "\",\"remindBeforeMinutes\":" + minutes + "}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        Number id = JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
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

    private ResultActions createRaw(String token, String body) throws Exception {
        return mockMvc.perform(post("/tasks")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private long createWithRemind(String token, String title) throws Exception {
        LocalDateTime remindAt = LocalDateTime.now().plusHours(2).withNano(0);
        ResultActions actions = createRaw(token, "{\"title\":\"" + title + "\",\"remindAt\":\""
                + FMT.format(remindAt) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        Number id = JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
    }

    private long createRepeat(String token, String title) throws Exception {
        ResultActions actions = createRaw(token, "{\"title\":\"" + title
                + "\",\"repeatIntervalDays\":7,\"repeatAnchorDate\":\"" + PeriodCalculator.today() + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
        Number id = JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
    }

    private ResultActions updateRaw(String token, long id, String body) throws Exception {
        return mockMvc.perform(put("/tasks/" + id)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void complete(String token, long id) throws Exception {
        // 一次性任务必须按 待办 -> 进行中 -> 已完成 走
        mockMvc.perform(put("/tasks/" + id + "/status").param("status", "1")
                .header("Authorization", "Bearer " + token));
        mockMvc.perform(put("/tasks/" + id + "/status").param("status", "2")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    private LocalDateTime remindAtOf(long id) {
        return jdbcTemplate.queryForObject("SELECT remind_at FROM task WHERE id = ?",
                LocalDateTime.class, id);
    }

    private LocalDateTime remindedAtOf(long id) {
        return jdbcTemplate.queryForObject("SELECT reminded_at FROM task WHERE id = ?",
                LocalDateTime.class, id);
    }

    private void markReminded(long id) {
        jdbcTemplate.update("UPDATE task SET reminded_at = ? WHERE id = ?",
                LocalDateTime.now(), id);
    }

    private void insertUnreadNotification(long taskId) {
        Long userId = jdbcTemplate.queryForObject("SELECT user_id FROM task WHERE id = ?",
                Long.class, taskId);
        jdbcTemplate.update("INSERT INTO notification "
                        + "(user_id, task_id, type, title, content, dedup_key, read_at, created_at) "
                        + "VALUES (?, ?, 'TASK_REMIND', '任务提醒', '旧提醒', ?, NULL, ?)",
                userId, taskId, "test:" + UUID.randomUUID(), LocalDateTime.now());
    }

    private int countUnreadNotification(long taskId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE task_id = ? AND read_at IS NULL",
                Integer.class, taskId);
    }
}
