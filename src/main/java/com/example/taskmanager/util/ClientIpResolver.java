package com.example.taskmanager.util;

import com.example.taskmanager.config.ProxyProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * 解析客户端真实 IP，给登录限流用
 *
 * 安全前提：X-Forwarded-For 和 X-Real-IP 都是客户端能伪造的请求头，
 * 所以只在「直连来源是受信代理」时才看它们。判断顺序：
 *
 * 1. remoteAddr 不在白名单 → 直接返回 remoteAddr，头一概不看
 * 2. 在名单内 → X-Forwarded-For 从右往左找第一个不受信的地址。
 *    理由是 Nginx 用 $proxy_add_x_forwarded_for 往右追加，最右边那一跳才是它亲眼看到的；
 *    左边的部分可能是客户端自己塞进来的。
 * 3. 整条链都是受信地址、或者根本没这个头 → 退回 X-Real-IP，再不行用 remoteAddr。
 *
 * 这样直连 8080 的人伪造头没用，走反代的人也没法用伪造的左边几跳干扰计数。
 */
@Component
public class ClientIpResolver {

    private static final String HEADER_FORWARDED_FOR = "X-Forwarded-For";
    private static final String HEADER_REAL_IP = "X-Real-IP";

    private final ProxyProperties properties;

    public ClientIpResolver(ProxyProperties properties) {
        this.properties = properties;
    }

    public String resolve(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        if (!isTrusted(remote)) {
            return remote;
        }

        String forwarded = request.getHeader(HEADER_FORWARDED_FOR);
        if (forwarded != null && !forwarded.isBlank()) {
            String[] hops = forwarded.split(",");
            for (int i = hops.length - 1; i >= 0; i--) {
                String ip = hops[i].trim();
                if (!ip.isEmpty() && !isTrusted(ip)) {
                    return ip;
                }
            }
        }

        String real = request.getHeader(HEADER_REAL_IP);
        if (real != null && !real.isBlank() && !isTrusted(real.trim())) {
            return real.trim();
        }

        return remote;
    }

    private boolean isTrusted(String address) {
        if (address == null || properties.getTrustedAddresses() == null) {
            return false;
        }
        return properties.getTrustedAddresses().contains(address);
    }
}
