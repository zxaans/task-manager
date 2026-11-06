package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 生产环境关掉接口文档
 *
 * 接口文档本身是给攻击者画地图的：所有路径、参数、数据结构一览无余。
 * 开发时开着方便，上线必须能一键关掉，而且关掉后不能残留可访问的入口。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "springdoc.api-docs.enabled=false",
        "springdoc.swagger-ui.enabled=false"
})
class SwaggerDisabledTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void apiDocsShouldBeGone() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.NOT_FOUND));
    }

    @Test
    void swaggerUiShouldBeGone() throws Exception {
        mockMvc.perform(get("/doc.html"))
                .andExpect(status().isNotFound());
    }
}
