package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.example.taskmanager.util.JwtUtil;
import com.jayway.jsonpath.JsonPath;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 登录接口集成测试
 *
 * @SpringBootTest 启动完整上下文（含数据库），@Transactional 让写操作回滚。
 * 登录只读，但仍保留 @Transactional 与其他测试保持一致。
 * 测试密钥用 TestPropertySource 注入，不依赖本机 .env。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + AuthControllerTest.TEST_SECRET)
class AuthControllerTest {

    /** 测试专用密钥，至少 32 字节；与生产密钥无关 */
    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtUtil jwtUtil;

    /**
     * 成功路径：正确密码拿到 token，且 token 能被同一套密钥解析
     */
    @Test
    void loginWithCorrectPasswordShouldReturnVerifiableToken() throws Exception {
        String body = """
                {"username":"admin","password":"admin123"}
                """;

        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.username").value("admin"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String token = JsonPath.read(response, "$.data.token");
        Claims claims = jwtUtil.parseToken(token);
        assertTrue(Long.parseLong(claims.getSubject()) > 0, "subject 应为用户 ID");
        assertEquals("admin", claims.get("username"));
        assertNotNull(claims.getId(), "新签发的 token 必须带 jti，注销功能依赖它");
    }

    /**
     * 失败路径：密码错误返回统一错误码，且不返回数据
     */
    @Test
    void loginWithWrongPasswordShouldReturnLoginFailed() throws Exception {
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.LOGIN_FAILED))
                .andExpect(jsonPath("$.message").value("用户名或密码错误"));
    }

    /**
     * 失败路径：用户不存在也返回同一句提示，防止用户名枚举
     */
    @Test
    void loginWithUnknownUserShouldReturnSameMessage() throws Exception {
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nobody\",\"password\":\"whatever\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.LOGIN_FAILED))
                .andExpect(jsonPath("$.message").value("用户名或密码错误"));
    }

    /**
     * 注册成功：直接拿 token，昵称默认与用户名相同，且能立刻用新账号登录
     */
    @Test
    void registerShouldCreateUserAndReturnToken() throws Exception {
        String username = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        String response = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"abc12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.username").value(username))
                .andExpect(jsonPath("$.data.nickname").value(username))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String token = JsonPath.read(response, "$.data.token");
        Claims claims = jwtUtil.parseToken(token);
        assertTrue(Long.parseLong(claims.getSubject()) > 1, "新用户 ID 应大于初始 admin");
        assertEquals(username, claims.get("username"));

        // 注册后能直接用同一套账号密码登录
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"abc12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    /**
     * 失败路径：用户名已存在
     */
    @Test
    void registerWithTakenUsernameShouldFail() throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"abc12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.USERNAME_TAKEN));
    }

    /**
     * 失败路径：用户名不满足长度/字符规则，交给 @Valid 拦下
     */
    @Test
    void registerWithInvalidUsernameShouldFailValidation() throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ab\",\"password\":\"abc12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    /**
     * 昵称跟编辑资料共用同一套白名单：注册时就不该放行空格和尖括号
     */
    @Test
    void registerWithInvalidNicknameShouldFailValidation() throws Exception {
        String username = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        for (String nickname : new String[]{"阿 鱼", "<script>", "鱼鱼🐋"}) {
            mockMvc.perform(post("/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + username + "\",\"password\":\"abc12345\","
                                    + "\"nickname\":\"" + nickname + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
        }
    }

    /**
     * 昵称长度按码点 2-20：一个汉字算 1，一个 emoji 也只算 1（但 emoji 已经被字符集拦了）
     */
    @Test
    void registerWithOneCodePointNicknameShouldFail() throws Exception {
        String username = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"abc12345\","
                                + "\"nickname\":\"鱼\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    /**
     * 合规昵称正常落库
     */
    @Test
    void registerWithValidNicknameShouldSucceed() throws Exception {
        String username = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"abc12345\","
                                + "\"nickname\":\"阿鱼\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.nickname").value("阿鱼"));
    }

    /**
     * /auth/me 只返回展示字段，密码哈希不能出现在响应里
     */
    @Test
    void profileShouldReturnCurrentUserWithoutSensitiveFields() throws Exception {
        String token = loginAndGetToken();

        mockMvc.perform(get("/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.username").value("admin"))
                .andExpect(jsonPath("$.data.nickname").isNotEmpty())
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.data.password").doesNotExist());
    }

    /**
     * 注销之后，同一张 token 必须立刻失效，而不是等它自然过期
     */
    @Test
    void logoutShouldRevokeTokenImmediately() throws Exception {
        String token = loginAndGetToken();

        mockMvc.perform(post("/auth/logout")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        mockMvc.perform(get("/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.TOKEN_REVOKED));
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
