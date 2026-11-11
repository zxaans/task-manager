package com.example.taskmanager.service;

import com.example.taskmanager.config.PushProperties;
import com.example.taskmanager.service.impl.HttpPushNotifier;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 外推通道的请求形状
 *
 * 重点不是「能发出去」，而是：没启用时一条请求都不发；启用时请求地址、方法、
 * 关键字段对得上；失败要抛出去让扫描器决定吞不吞。
 */
class HttpPushNotifierTest {

    private PushProperties props(boolean enabled, String type, String token) {
        PushProperties properties = new PushProperties();
        properties.setEnabled(enabled);
        properties.setType(type);
        properties.setToken(token);
        return properties;
    }

    @Test
    void disabledShouldSendNothing() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        new HttpPushNotifier(props(false, "pushplus", "tk"), builder).send("hi");

        server.verify();
    }

    @Test
    void missingTokenShouldSendNothing() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        new HttpPushNotifier(props(true, "pushplus", ""), builder).send("hi");

        server.verify();
    }

    @Test
    void pushplusShouldPostExpectedJson() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://www.pushplus.plus/send"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"token":"tk","title":"TaskFlow 提醒","content":"hi","template":"txt"}
                        """))
                .andRespond(withSuccess());

        new HttpPushNotifier(props(true, "pushplus", "tk"), builder).send("hi");

        server.verify();
    }

    @Test
    void wecomShouldPostExpectedJson() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=wk"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"msgtype":"text","text":{"content":"hi"}}
                        """))
                .andRespond(withSuccess());

        new HttpPushNotifier(props(true, "wecom", "wk"), builder).send("hi");

        server.verify();
    }

    @Test
    void failureShouldPropagateToCaller() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://www.pushplus.plus/send"))
                .andRespond(withServerError());

        HttpPushNotifier notifier = new HttpPushNotifier(props(true, "pushplus", "tk"), builder);

        assertThrows(RuntimeException.class, () -> notifier.send("hi"));
    }
}
