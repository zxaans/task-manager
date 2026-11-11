package com.example.taskmanager.util;

import com.example.taskmanager.config.ProxyProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 客户端 IP 解析的安全边界
 *
 * 核心是两件事：直连的人伪造头没用；走反代的人也没法用伪造的左边几跳干扰限流计数。
 */
class ClientIpResolverTest {

    private static final String LOOPBACK = "127.0.0.1";
    private static final String CLIENT = "198.51.100.9";
    private static final String ATTACKER = "203.0.113.7";

    private ClientIpResolver resolver() {
        return new ClientIpResolver(new ProxyProperties());
    }

    private MockHttpServletRequest requestFrom(String remoteAddr) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddr);
        return request;
    }

    @Test
    void directClientCannotSpoofForwardedHeaders() {
        MockHttpServletRequest request = requestFrom(ATTACKER);
        request.addHeader("X-Forwarded-For", "1.2.3.4");
        request.addHeader("X-Real-IP", "5.6.7.8");

        // 没经过受信代理，两个头都不该被采信
        assertEquals(ATTACKER, resolver().resolve(request));
    }

    @Test
    void behindTrustedProxyUsesForwardedFor() {
        MockHttpServletRequest request = requestFrom(LOOPBACK);
        request.addHeader("X-Forwarded-For", CLIENT);

        assertEquals(CLIENT, resolver().resolve(request));
    }

    @Test
    void behindTrustedProxyIgnoresSpoofedLeftHops() {
        // 攻击者自己塞了 1.2.3.4，Nginx 在右边追加了真实地址
        MockHttpServletRequest request = requestFrom(LOOPBACK);
        request.addHeader("X-Forwarded-For", "1.2.3.4, " + ATTACKER);

        // 从右往左取第一个非受信地址，伪造的左边被跳过
        assertEquals(ATTACKER, resolver().resolve(request));
    }

    @Test
    void chainOfTrustedProxiesFallsBackToRealIp() {
        MockHttpServletRequest request = requestFrom(LOOPBACK);
        request.addHeader("X-Forwarded-For", LOOPBACK);
        request.addHeader("X-Real-IP", CLIENT);

        assertEquals(CLIENT, resolver().resolve(request));
    }

    @Test
    void behindTrustedProxyWithoutHeadersUsesRemoteAddr() {
        MockHttpServletRequest request = requestFrom(LOOPBACK);

        assertEquals(LOOPBACK, resolver().resolve(request));
    }

    @Test
    void ipv6LoopbackCountsAsTrusted() {
        MockHttpServletRequest request = requestFrom("0:0:0:0:0:0:0:1");
        request.addHeader("X-Forwarded-For", CLIENT);

        assertEquals(CLIENT, resolver().resolve(request));
    }

    @Test
    void blankHopsAreSkipped() {
        MockHttpServletRequest request = requestFrom(LOOPBACK);
        request.addHeader("X-Forwarded-For", " , " + CLIENT);

        assertEquals(CLIENT, resolver().resolve(request));
    }

    @Test
    void customTrustedListIsHonored() {
        ProxyProperties properties = new ProxyProperties();
        properties.setTrustedAddresses(List.of("10.0.0.5"));
        ClientIpResolver custom = new ClientIpResolver(properties);

        MockHttpServletRequest proxied = requestFrom("10.0.0.5");
        proxied.addHeader("X-Forwarded-For", CLIENT);
        assertEquals(CLIENT, custom.resolve(proxied));

        // 换成自定义名单后，回环地址不再受信，头就不该看了
        MockHttpServletRequest loopback = requestFrom(LOOPBACK);
        loopback.addHeader("X-Forwarded-For", CLIENT);
        assertEquals(LOOPBACK, custom.resolve(loopback));
    }
}
