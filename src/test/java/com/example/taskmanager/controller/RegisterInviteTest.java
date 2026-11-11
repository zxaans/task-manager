package com.example.taskmanager.controller;

import com.example.taskmanager.support.TestTokenBlacklistConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 注册准入：配了邀请码之后的校验
 *
 * 不带、带错都拒绝，带对才放行。邀请码为空时表示不校验，这个场景由
 * 其他注册测试（不带 inviteCode 也能成功）间接覆盖。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "auth.register.enabled=true",
        "auth.register.invite-code=tf-test-2026"
})
class RegisterInviteTest {

    @Autowired
    private MockMvc mockMvc;

    private String randomUsername() {
        return "i" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String body(String username, String inviteCode) {
        String invite = inviteCode == null ? "" : ",\"inviteCode\":\"" + inviteCode + "\"";
        return "{\"username\":\"" + username + "\",\"password\":\"abc12345\"" + invite + "}";
    }

    @Test
    void missingInviteCodeShouldBeRejected() throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(randomUsername(), null)))
                .andExpect(jsonPath("$.code").value(30016));
    }

    @Test
    void wrongInviteCodeShouldBeRejected() throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(randomUsername(), "wrong-code")))
                .andExpect(jsonPath("$.code").value(30016));
    }

    @Test
    void correctInviteCodeShouldRegister() throws Exception {
        String username = randomUsername();
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(username, "tf-test-2026")))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.username").value(username));
    }
}
