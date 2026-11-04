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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * JWT 过滤器集成测试
 *
 * MockMvc 会自动挂上容器里的 Filter Bean，所以这里测的就是真实链路。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + JwtAuthFilterTest.TEST_SECRET)
class JwtAuthFilterTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private MockMvc mockMvc;

    /**
     * 不带 token 访问受保护接口：401 + 未授权错误码
     */
    @Test
    void requestWithoutTokenShouldBeRejected() throws Exception {
        mockMvc.perform(get("/tasks"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.UNAUTHORIZED));
    }

    /**
     * 带合法 token 访问受保护接口：放行
     */
    @Test
    void requestWithValidTokenShouldPass() throws Exception {
        String token = loginAndGetToken();

        mockMvc.perform(get("/tasks")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    /**
     * 伪造 token：401 + token 无效
     */
    @Test
    void requestWithGarbageTokenShouldBeRejected() throws Exception {
        mockMvc.perform(get("/tasks")
                        .header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TOKEN_INVALID));
    }

    /**
     * 登录接口本身不能被过滤器挡住，否则谁都登不进来
     */
    @Test
    void loginEndpointShouldStayPublic() throws Exception {
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    private String loginAndGetToken() throws Exception {
        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }
}
