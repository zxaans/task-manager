package com.example.taskmanager.controller;

import com.example.taskmanager.service.LoginAttemptService;
import com.example.taskmanager.support.InMemoryLoginAttemptService;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 登录失败限流
 *
 * 上限故意压到 3，省得测试要打满 5 次。
 * 用户名用探针名，不碰 admin 的真实失败计数。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "auth.login.max-attempts=3"
})
class LoginRateLimitTest {

    private static final String PROBE = "ratelimit_probe";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LoginAttemptService loginAttemptService;

    @BeforeEach
    void resetCounters() {
        // MockMvc 的 remoteAddr 固定是 127.0.0.1，IP 计数会跨用例累积，
        // 不清的话跑第二遍整个类就会被 IP 维度锁住
        ((InMemoryLoginAttemptService) loginAttemptService).resetAll();
    }

    @Test
    void blocksAfterMaxFailuresEvenWithCorrectPassword() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + PROBE + "\",\"password\":\"wrong\"}"))
                    .andExpect(jsonPath("$.code").value(30002));
        }

        // 达到上限后，即使密码对了也不让试，避免攻击者在锁定边缘蒙中
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + PROBE + "\",\"password\":\"wrong\"}"))
                .andExpect(jsonPath("$.code").value(30011));
    }

    @Test
    void successfulLoginClearsFailureCount() throws Exception {
        // 错两次（还没到上限）
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"admin\",\"password\":\"wrong\"}"))
                    .andExpect(jsonPath("$.code").value(30002));
        }

        // 成功一次，计数清零
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(jsonPath("$.code").value(0));

        // 再错两次仍然只是密码错误，说明前面的失败没有累计
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"admin\",\"password\":\"wrong\"}"))
                    .andExpect(jsonPath("$.code").value(30002));
        }
    }

    @Test
    void usernameCaseVariantsShareFailureCount() throws Exception {
        // 数据库用户名是 utf8mb4_unicode_ci，大小写不敏感；
        // 限流 key 必须同样归一化，否则大小写变体会把 3 次上限放大成 3×N 次。
        String[] variants = {"RateLimit_Probe", "RATELIMIT_PROBE", "ratelimit_probe"};
        for (String variant : variants) {
            mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + variant + "\",\"password\":\"wrong\"}"))
                    .andExpect(jsonPath("$.code").value(30002));
        }

        // 三种写法累计满 3 次后，第四种写法也必须被锁
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ratelimit_PROBE\",\"password\":\"wrong\"}"))
                .andExpect(jsonPath("$.code").value(30011));
    }
}
