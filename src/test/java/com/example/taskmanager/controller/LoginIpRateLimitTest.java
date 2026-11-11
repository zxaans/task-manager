package com.example.taskmanager.controller;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 登录限流的 IP 维度
 *
 * 用户名阈值放到 100，确保这里失败只可能是 IP 维度触发的；
 * IP 上限压到 3，省得测试要打满 20 次。
 * 独立 @TestPropertySource 会起一个独立的 Spring 上下文，不污染 LoginRateLimitTest 的内存计数。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "auth.login.max-attempts=100",
        "auth.login.ip-max-attempts=3"
})
class LoginIpRateLimitTest {

    private static final String ATTACKER_IP = "203.0.113.7";
    private static final String OTHER_IP = "203.0.113.8";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryLoginAttemptService loginAttemptService;

    @BeforeEach
    void resetCounters() {
        loginAttemptService.resetAll();
    }

    private MockHttpServletRequestBuilder loginFrom(String ip, String username, String password) {
        return post("/auth/login")
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }

    @Test
    void blocksAfterIpMaxFailuresEvenAcrossDifferentUsernames() throws Exception {
        // 同一个出口 IP 换三个用户名各错一次，用户名维度一次都没超
        for (String username : new String[]{"ip_probe_a", "ip_probe_b", "ip_probe_c"}) {
            mockMvc.perform(loginFrom(ATTACKER_IP, username, "wrong"))
                    .andExpect(jsonPath("$.code").value(30002));
        }

        // 第四次换全新的用户名，仍然被 IP 维度拦下
        mockMvc.perform(loginFrom(ATTACKER_IP, "ip_probe_d", "wrong"))
                .andExpect(jsonPath("$.code").value(30011));
    }

    @Test
    void otherIpIsNotAffected() throws Exception {
        for (String username : new String[]{"ip_probe_a", "ip_probe_b", "ip_probe_c"}) {
            mockMvc.perform(loginFrom(ATTACKER_IP, username, "wrong"))
                    .andExpect(jsonPath("$.code").value(30002));
        }

        // 换一个来源 IP，计数是独立的
        mockMvc.perform(loginFrom(OTHER_IP, "ip_probe_e", "wrong"))
                .andExpect(jsonPath("$.code").value(30002));
    }

    @Test
    void successfulLoginClearsUsernameButNotIpCounter() throws Exception {
        mockMvc.perform(loginFrom(ATTACKER_IP, "ip_probe_a", "wrong"))
                .andExpect(jsonPath("$.code").value(30002));
        mockMvc.perform(loginFrom(ATTACKER_IP, "ip_probe_b", "wrong"))
                .andExpect(jsonPath("$.code").value(30002));

        // 同一 IP 上有人登录成功：用户名维度清零，IP 维度不动，避免 NAT 下互相顶掉记录
        mockMvc.perform(loginFrom(ATTACKER_IP, "admin", "admin123"))
                .andExpect(jsonPath("$.code").value(0));

        // 第三次失败后 IP 计数到 3，下一次就被锁
        mockMvc.perform(loginFrom(ATTACKER_IP, "ip_probe_c", "wrong"))
                .andExpect(jsonPath("$.code").value(30002));
        mockMvc.perform(loginFrom(ATTACKER_IP, "ip_probe_d", "wrong"))
                .andExpect(jsonPath("$.code").value(30011));
    }

    @Test
    void behindReverseProxyRateLimitFollowsForwardedIp() throws Exception {
        // 反代场景：TCP 来源是本机 Nginx，真实客户端地址在 X-Forwarded-For 里
        for (String username : new String[]{"proxy_probe_a", "proxy_probe_b", "proxy_probe_c"}) {
            mockMvc.perform(loginViaProxy(ATTACKER_IP, username, "wrong"))
                    .andExpect(jsonPath("$.code").value(30002));
        }

        // 第四次已经打满 IP 维度，说明计数按真实客户端算，不是按 127.0.0.1
        mockMvc.perform(loginViaProxy(ATTACKER_IP, "proxy_probe_d", "wrong"))
                .andExpect(jsonPath("$.code").value(30011));

        // 换一个真实客户端，计数独立，没被同一台 Nginx 连坐
        mockMvc.perform(loginViaProxy(OTHER_IP, "proxy_probe_e", "wrong"))
                .andExpect(jsonPath("$.code").value(30002));
    }

    private MockHttpServletRequestBuilder loginViaProxy(String forwardedIp, String username, String password) {
        return post("/auth/login")
                .with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    request.addHeader("X-Forwarded-For", forwardedIp);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }
}
