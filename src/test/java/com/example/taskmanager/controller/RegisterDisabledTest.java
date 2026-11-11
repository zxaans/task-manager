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
 * 注册准入：紧急制动
 *
 * REGISTER_ENABLED=false 时整个注册接口拒绝，连邀请码都不看。
 * 上线后如果被刷注册，翻这个开关就能止血，不用改代码重新打包。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "auth.register.enabled=false",
        "auth.register.invite-code="
})
class RegisterDisabledTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void registerShouldBeRejectedWhenDisabled() throws Exception {
        String username = "d" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"abc12345\"}"))
                .andExpect(jsonPath("$.code").value(30015));
    }
}
