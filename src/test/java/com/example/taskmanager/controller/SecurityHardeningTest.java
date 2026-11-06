package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 安全响应头 + 异常边界
 *
 * 之前坏 JSON、路径参数类型不对、静态资源不存在都会掉进通用 Exception，
 * 一律 500/19999，既刷日志又把"服务内部出错了"暴露给探测者。
 * 这组用例盯住三件事：输入错误是 4xx/参数错误、资源不存在是 404、安全头必须带上。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=test-only-secret-key-0123456789abcdef")
class SecurityHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    private String token;

    @BeforeEach
    void login() throws Exception {
        String response = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andReturn().getResponse().getContentAsString();
        token = JsonPath.read(response, "$.data.token");
    }

    @Test
    void malformedJsonShouldBeParamError() throws Exception {
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad json"))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void pathTypeMismatchShouldBeParamError() throws Exception {
        mockMvc.perform(get("/tasks/abc")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void missingStaticResourceShouldBeNotFound() throws Exception {
        mockMvc.perform(get("/js/not-exist.js"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.NOT_FOUND));
    }

    @Test
    void responsesCarrySecurityHeaders() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().exists("Content-Security-Policy"));
    }
}
