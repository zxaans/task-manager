package com.example.taskmanager.service.impl;

import com.example.taskmanager.config.PushProperties;
import com.example.taskmanager.service.PushNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * 把提醒推到手机
 *
 * 三个渠道共用一套配置，靠 type 切换。默认关闭；enabled=false 或 token 为空时
 * send 直接返回，扫描器不用担心多跑一次请求。
 *
 * 失败不在这里吞：抛给调用方，由扫描器决定记日志还是继续。
 */
@Slf4j
@Component
public class HttpPushNotifier implements PushNotifier {

    private static final String PUSHPLUS_URL = "https://www.pushplus.plus/send";
    private static final String SERVERCHAN_URL = "https://sctapi.ftqq.com/%s.send";
    private static final String WECOM_URL = "https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=%s";

    private final PushProperties properties;
    private final RestClient client;

    public HttpPushNotifier(PushProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        this.client = builder.build();
    }

    @Override
    public void send(String text) {
        if (!properties.isEnabled() || !StringUtils.hasText(properties.getToken())) {
            return;
        }
        switch (properties.getType()) {
            case "serverchan" -> sendServerChan(text);
            case "wecom" -> sendWeCom(text);
            default -> sendPushPlus(text);
        }
        log.info("外部推送已发送: type={}", properties.getType());
    }

    private void sendPushPlus(String text) {
        client.post().uri(PUSHPLUS_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "token", properties.getToken(),
                        "title", "TaskFlow 提醒",
                        "content", text,
                        "template", "txt"))
                .retrieve()
                .toBodilessEntity();
    }

    private void sendServerChan(String text) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("title", "TaskFlow 提醒");
        form.add("desp", text);
        client.post().uri(SERVERCHAN_URL.formatted(properties.getToken()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity();
    }

    private void sendWeCom(String text) {
        client.post().uri(WECOM_URL.formatted(properties.getToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("msgtype", "text", "text", Map.of("content", text)))
                .retrieve()
                .toBodilessEntity();
    }
}
