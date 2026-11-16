package com.example.taskmanager.util;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.entity.SysUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * JWT 签发与解析工具
 *
 * 算法固定 HS256，密钥从 JWT_SECRET（.env 或环境变量）注入。
 * 签名时必须显式指定 HS256：jjwt 的 signWith(Key) 会按密钥长度自动升级算法，
 * 50 字节的密钥会被悄悄选成 HS384，和文档、.env.example 写的 HS256 对不上。
 * 解析侧 verifyWith(Key) 会读 token 头里的 alg，所以改完后旧 token 仍然有效。
 * 密钥不足 32 字节时直接启动失败：HS256 的安全下限就是 256 位，
 * 与其带着弱密钥悄悄跑，不如让问题在启动时就暴露。
 */
@Component
public class JwtUtil {

    /** HS256 要求密钥至少 256 位，即 32 字节 */
    private static final int MIN_SECRET_BYTES = 32;

    /**
     * payload 白名单：只允许身份标识、版本、编号和时间，密码/手机号这类永远不该进来。
     * 签发后立刻校验一遍，防止以后有人顺手加 claim 把敏感字段带进 token。
     *
     * 新增 claim 必须同步改这里，否则 generateToken 会抛 IllegalStateException，登录直接 500。
     */
    private static final Set<String> ALLOWED_CLAIMS =
            Set.of("sub", "username", "ver", "jti", "iat", "exp");

    private final SecretKey secretKey;
    private final long expirationMillis;

    public JwtUtil(JwtProperties properties) {
        String secret = properties.getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT 密钥未配置或长度不足 " + MIN_SECRET_BYTES + " 字节："
                            + "请设置环境变量 JWT_SECRET，或在项目根目录的 .env 里配置（参考 .env.example）");
        }
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMillis = properties.getExpirationMinutes() * 60_000L;
    }

    /**
     * 签发 token
     *
     * subject 放用户 ID，username 放自定义 claim；
     * 不放密码、角色等敏感或易变信息（token 是签名不是加密，内容谁都能看）。
     *
     * jti 是这张 token 的唯一编号：注销时把它写进 Redis 黑名单，
     * 只作废这一张，不动同账号在其他设备上的 token。
     *
     * ver 是用户的 token 版本：改密码或被踢下线时库里 +1，
     * 过滤器一比就知道这张 token 是不是"上一代"的。
     */
    public String generateToken(SysUser user) {
        Date now = new Date();
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(user.getId()))
                .claim("username", user.getUsername())
                .claim("ver", user.getTokenVersion() == null ? 0 : user.getTokenVersion())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expirationMillis))
                .signWith(secretKey, Jwts.SIG.HS256)
                .compact();
        // 防手滑：签发后立刻解析校验，payload 出现白名单外字段就拒绝签发
        assertAllowedClaims(parseToken(token));
        return token;
    }

    /**
     * 解析并校验 token（签名 + 有效期）
     *
     * @param token 不带 Bearer 前缀的原始 token
     * @return 载荷
     * @throws io.jsonwebtoken.ExpiredJwtException token 已过期
     * @throws io.jsonwebtoken.JwtException        签名不合法、格式错误等
     */
    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * 断言 payload 只包含白名单字段。
     *
     * 包级可见，测试可以直接构造带敏感字段的 token 验证会被拒。
     */
    void assertAllowedClaims(Claims claims) {
        Set<String> extra = new HashSet<>(claims.keySet());
        extra.removeAll(ALLOWED_CLAIMS);
        if (!extra.isEmpty()) {
            throw new IllegalStateException("JWT payload 含白名单外字段: " + extra);
        }
    }

    /**
     * token 有效期（秒），用于登录响应里的 expiresIn
     */
    public long getExpirationSeconds() {
        return expirationMillis / 1000;
    }

    /**
     * token 剩余有效秒数，用于黑名单 TTL
     *
     * 只保留"还没过期的那一段时间"：token 过期后签名校验本身就会拒绝它，
     * 黑名单再留一份只会白占内存。
     *
     * @param claims 已解析的载荷
     * @return 剩余秒数，已过期返回 0
     */
    public long getRemainingSeconds(Claims claims) {
        Date expiration = claims.getExpiration();
        if (expiration == null) {
            return 0;
        }
        long remaining = (expiration.getTime() - System.currentTimeMillis()) / 1000;
        return Math.max(remaining, 0);
    }
}
