package com.example.taskmanager.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * refresh token 哈希
 *
 * 库里只存 SHA-256，不存原串：拿到库也还原不出一张能用的凭证。
 * refresh token 本身是 256 位随机数，不需要 BCrypt 那种慢哈希；
 * 慢哈希是给低熵密码用的，这里用普通的 SHA-256 足够。
 */
public final class TokenHashUtil {

    private TokenHashUtil() {
    }

    /**
     * 计算 SHA-256 十六进制串（小写，64 个字符）
     *
     * @param rawToken refresh token 原串
     * @return 十六进制哈希，和 refresh_token.token_hash 的 CHAR(64) 对齐
     */
    public static String sha256Hex(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // 每个标准 JVM 都有 SHA-256，真没有说明运行环境坏了
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }
}
