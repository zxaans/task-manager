package com.example.taskmanager.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * JWT 配置项
 *
 * @ConfigurationProperties 把 application.yml 里的 jwt.* 绑定成对象，
 * 比在每个类里散落 @Value 好维护，白名单也能直接配成列表。
 */
@Data
@Component
@ConfigurationProperties(prefix = "jwt")
public class JwtProperties {

    /** HS256 签名密钥，至少 32 字节；来自 .env 或环境变量 JWT_SECRET */
    private String secret;

    /** access token 有效期（分钟） */
    private long expirationMinutes = 30;

    /** 免登录路径，Ant 风格，相对 context-path（即不写 /api 前缀） */
    private List<String> whitelist = new ArrayList<>();

    /** refresh token 相关配置 */
    private Refresh refresh = new Refresh();

    @Data
    public static class Refresh {

        /** 单张票的滑动有效期（天） */
        private long expirationDays = 7;

        /** 家族绝对寿命（天），刷新不延长 */
        private long maxLifetimeDays = 30;

        /** 并发宽限秒数：轮换后这段时间内旧票还能换回同一张新票 */
        private long graceSeconds = 5;

        /** Cookie 基础名；cookieSecure=true 时实际名字会加 __Secure- 前缀 */
        private String cookieName = "taskflow-refresh";

        /** 是否给 Cookie 加 Secure；本地 HTTP 为 false，生产必须 true */
        private boolean cookieSecure = false;
    }
}
