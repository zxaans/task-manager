package com.example.taskmanager.util;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * 恢复码的生成与归一化
 *
 * 20 位、分四组，字符集 31 个（23 个字母 + 8 个数字，去掉 I/L/O/0/1），
 * 熵约 99 bit。这个强度不需要慢哈希，存 SHA-256 就够（见 TokenHashUtil 的说明）。
 *
 * 归一化放在这里而不是散在调用处：用户输入大小写、连字符、空格都可能不一样，
 * 只要有一处忘了归一化，就会出现「码没错但对不上」的怪问题。
 */
public final class RecoveryCodeUtil {

    /** 去掉 I/L/O/0/1：念不清、抄也容易错 */
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private static final int GROUPS = 4;
    private static final int GROUP_SIZE = 5;
    private static final int RAW_LENGTH = GROUPS * GROUP_SIZE;

    private static final SecureRandom RANDOM = new SecureRandom();

    private RecoveryCodeUtil() {
    }

    /**
     * 生成一张新码，返回带连字符的展示形式：XXXXX-XXXXX-XXXXX-XXXXX
     */
    public static String generate() {
        StringBuilder raw = new StringBuilder(RAW_LENGTH);
        for (int i = 0; i < RAW_LENGTH; i++) {
            raw.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }

        StringBuilder display = new StringBuilder(RAW_LENGTH + GROUPS - 1);
        for (int group = 0; group < GROUPS; group++) {
            if (group > 0) {
                display.append('-');
            }
            display.append(raw, group * GROUP_SIZE, (group + 1) * GROUP_SIZE);
        }
        return display.toString();
    }

    /**
     * 归一化：去空白、去连字符、转大写
     *
     * 必须带 Locale.ROOT：土耳其语环境下 'i' 会变成 'İ'，用户输小写永远对不上。
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("-", "")
                .replaceAll("\\s", "")
                .toUpperCase(Locale.ROOT);
    }

    /**
     * 入库/比对用的哈希：先归一化，再 SHA-256
     */
    public static String hash(String raw) {
        return TokenHashUtil.sha256Hex(normalize(raw));
    }
}
