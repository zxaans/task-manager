package com.example.taskmanager.filter;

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
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 任务归属隔离测试
 *
 * 验证「登录用户只能看到和操作自己的任务」这条线真的生效，
 * 而不是只在 SQL 里写了条件却没测过。
 *
 * 第二个用户直接用 JdbcTemplate 造数据，不走 sys_user 表：
 * 这里只关心任务查询是否带 user_id 条件，不需要真的能登录。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + TaskIsolationTest.TEST_SECRET)
class TaskIsolationTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    /** 数据库中不存在的用户ID，用来模拟"别人的任务" */
    private static final long OTHER_USER_ID = 9001L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 列表、详情、删除三条路径都不能碰到别人的任务
     */
    @Test
    void shouldNotSeeOrTouchOtherUsersTask() throws Exception {
        String token = login();
        long ownTaskId = createTask(token, "admin自己的任务");

        jdbcTemplate.update("INSERT INTO task (user_id, title) VALUES (?, ?)", OTHER_USER_ID, "别人的任务");
        Long otherTaskId = jdbcTemplate.queryForObject(
                "SELECT id FROM task WHERE user_id = ? ORDER BY id DESC LIMIT 1", Long.class, OTHER_USER_ID);

        // 列表只返回当前用户的任务
        mockMvc.perform(get("/tasks?pageSize=100")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.list[*].title", not(hasItem("别人的任务"))));

        // 详情：别人的任务按"不存在"处理，不暴露它到底存不存在
        mockMvc.perform(get("/tasks/" + otherTaskId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TASK_NOT_FOUND));

        // 删除：同样碰不到别人的任务，且任务仍在
        mockMvc.perform(delete("/tasks/" + otherTaskId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TASK_NOT_FOUND));
        Integer remaining = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM task WHERE id = ?", Integer.class, otherTaskId);
        org.junit.jupiter.api.Assertions.assertEquals(1, remaining, "别人的任务不应被删除");

        // 自己的任务能正常查到
        mockMvc.perform(get("/tasks/" + ownTaskId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    /**
     * 请求体里伪造 userId 无效，创建出来一定归属当前登录用户
     */
    @Test
    void createdTaskShouldIgnoreUserIdInBody() throws Exception {
        String token = login();

        mockMvc.perform(post("/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"伪造归属\",\"userId\":9001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.userId").value(1));
    }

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
}
