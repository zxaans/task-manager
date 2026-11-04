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

    /** token 有效期（分钟） */
    private long expirationMinutes = 120;

    /** 免登录路径，Ant 风格，相对 context-path（即不写 /api 前缀） */
    private List<String> whitelist = new ArrayList<>();
}
