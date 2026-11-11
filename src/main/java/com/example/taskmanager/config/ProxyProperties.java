package com.example.taskmanager.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 反向代理信任配置
 *
 * 只有来源地址在 trustedAddresses 里的请求，才会去读 X-Forwarded-For / X-Real-IP。
 * 直连的请求一律以 TCP 层的 remoteAddr 为准——那两个头客户端可以随便写。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.proxy")
public class ProxyProperties {

    /**
     * 受信代理地址
     *
     * 默认只信任本机回环：Nginx 和应用同机部署时，反代过来的请求 remoteAddr 就是 127.0.0.1。
     * 代理在别的机器或容器里时，把它的出口地址加进来（容器常见 172.17.0.1）。
     */
    private List<String> trustedAddresses = new ArrayList<>(List.of(
            "127.0.0.1",
            "::1",
            "0:0:0:0:0:0:0:1"));
}
