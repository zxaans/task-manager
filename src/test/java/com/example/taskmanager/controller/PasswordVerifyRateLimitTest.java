package com.example.taskmanager.controller;

import com.example.taskmanager.support.InMemoryPasswordVerifyLimiter;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 二次验密限流
 *
 * 用「改密码」这个入口触发：它走 UserPasswordVerifier，又不会留下状态（旧密码错就不改）。
 * 上限压到 3，省得打满 5 次。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "auth.password-verify.max-attempts=3"
})
class PasswordVerifyRateLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryPasswordVerifyLimiter limiter;

    @BeforeEach
    void resetCounters() {
        // 计数按 userId 存，同一个 admin 跨用例会累积，必须清
        limiter.resetAll();
    }

    private String loginAsAdmin() throws Exception {
        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }

    private void tryChangePassword(String token, String oldPassword) throws Exception {
        mockMvc.perform(put("/auth/password")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"oldPassword\":\"" + oldPassword + "\",\"newPassword\":\"whatever123\"}"));
    }

    @Test
    void blocksAfterMaxWrongPasswordsEvenWithCorrectOne() throws Exception {
        String token = loginAsAdmin();

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(put("/auth/password")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"oldPassword\":\"wrong\",\"newPassword\":\"whatever123\"}"))
                    .andExpect(jsonPath("$.code").value(30007));
        }

        // 到上限后即使旧密码是对的也不让试，避免在锁定边缘蒙中
        mockMvc.perform(put("/auth/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"admin123\",\"newPassword\":\"whatever123\"}"))
                .andExpect(jsonPath("$.code").value(30011));
    }

    @Test
    void wrongPasswordBelowLimitIsNotBlocked() throws Exception {
        String token = loginAsAdmin();

        // 只错一次，下一次用对的密码仍然能走到业务校验（这里是新旧相同 30008）
        tryChangePassword(token, "wrong");
        mockMvc.perform(put("/auth/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"admin123\",\"newPassword\":\"admin123\"}"))
                .andExpect(jsonPath("$.code").value(30008));
    }
}
