package com.example.taskmanager.util;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.entity.SysUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JWT 签名算法
 *
 * jjwt 的 signWith(Key) 会在密钥够长时自动挑更强的算法：
 * 50 字节的密钥会被选成 HS384，和文档、.env.example 写的 HS256 对不上。
 * 这里把算法钉死，顺便验证改完还能正常解析。
 */
class JwtUtilTest {

    /** 50 字节：正好超过 HS384 的 48 字节门槛，不改就会被自动升级成 HS384 */
    private static final String SECRET = "test-only-secret-key-0123456789abcdefghijklmnopqrs";

    private JwtUtil newJwtUtil() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(SECRET);
        properties.setExpirationMinutes(120);
        return new JwtUtil(properties);
    }

    private SysUser user() {
        return SysUser.builder()
                .id(1L)
                .username("admin")
                .tokenVersion(0)
                .build();
    }

    @Test
    void tokenHeaderUsesHs256Explicitly() {
        String token = newJwtUtil().generateToken(user());

        String headerJson = new String(
                Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);

        assertTrue(headerJson.contains("\"alg\":\"HS256\""), "实际 header: " + headerJson);
    }

    @Test
    void tokenStillParsesAfterPinningAlgorithm() {
        JwtUtil jwtUtil = newJwtUtil();
        String token = jwtUtil.generateToken(user());

        Claims claims = jwtUtil.parseToken(token);

        assertEquals("1", claims.getSubject());
        assertEquals("admin", claims.get("username", String.class));
        assertEquals(0, ((Number) claims.get("ver")).intValue());
    }

    @Test
    void oldTokensSignedWithHs384StillParse() {
        // 改代码前签发的 token 是 HS384，上线不能把所有人踢下线
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        long now = System.currentTimeMillis();
        String oldToken = Jwts.builder()
                .subject("1")
                .claim("username", "admin")
                .claim("ver", 0)
                .issuedAt(new Date(now))
                .expiration(new Date(now + 60_000))
                .signWith(key, Jwts.SIG.HS384)
                .compact();

        assertEquals("1", newJwtUtil().parseToken(oldToken).getSubject());
    }

    @Test
    void generatedTokenOnlyContainsAllowedClaims() {
        JwtUtil jwtUtil = newJwtUtil();
        Claims claims = jwtUtil.parseToken(jwtUtil.generateToken(user()));

        // 只允许身份、版本、编号和时间；失败说明有敏感字段被塞进了 payload
        assertTrue(Set.of("sub", "username", "ver", "jti", "iat", "exp").containsAll(claims.keySet()),
                "实际 payload 字段: " + claims.keySet());
    }

    @Test
    void rejectsTokenCarryingPasswordClaim() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        long now = System.currentTimeMillis();
        String badToken = Jwts.builder()
                .subject("1")
                .claim("password", "should-not-be-here")
                .issuedAt(new Date(now))
                .expiration(new Date(now + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        JwtUtil jwtUtil = newJwtUtil();
        Claims claims = jwtUtil.parseToken(badToken);
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> jwtUtil.assertAllowedClaims(claims));
        assertTrue(ex.getMessage().contains("password"));
    }
}
