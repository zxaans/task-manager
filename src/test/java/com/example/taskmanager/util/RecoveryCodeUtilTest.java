package com.example.taskmanager.util;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 恢复码的生成与归一化
 *
 * 字符集和长度是安全论证的一部分（31^20 ≈ 99 bit），写死断言防止有人
 * 「顺手把字母表改大一点」却没意识到格式变了。
 */
class RecoveryCodeUtilTest {

    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    @Test
    void generatedCodeShouldHaveExpectedShape() {
        String code = RecoveryCodeUtil.generate();
        assertEquals(23, code.length(), "四位一组、共四组，加三个连字符");
        assertEquals('-', code.charAt(5));
        assertEquals('-', code.charAt(11));
        assertEquals('-', code.charAt(17));
    }

    @Test
    void generatedCodeShouldUseSafeAlphabetOnly() {
        for (int i = 0; i < 200; i++) {
            String normalized = RecoveryCodeUtil.normalize(RecoveryCodeUtil.generate());
            assertEquals(20, normalized.length());
            for (char c : normalized.toCharArray()) {
                assertTrue(ALPHABET.indexOf(c) >= 0, "出现了字符集之外的字符: " + c);
            }
        }
    }

    @Test
    void generatedCodesShouldNotRepeat() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            assertTrue(seen.add(RecoveryCodeUtil.generate()), "生成了重复的恢复码");
        }
    }

    @Test
    void normalizeShouldStripSeparatorsAndFoldCase() {
        assertEquals("ABCDEFGHJK23456789AB",
                RecoveryCodeUtil.normalize(" abcde-fghjk-23456-789ab "));
        // 土耳其语环境下的 i 也不能变形
        assertEquals("IIII", RecoveryCodeUtil.normalize("i-i-i-i"));
    }

    @Test
    void hashShouldBeStableAndIndependentOfFormatting() {
        String code = "ABCDE-FGHJK-23456-789AB";
        assertEquals(RecoveryCodeUtil.hash(code),
                RecoveryCodeUtil.hash("abcde fghjk 23456 789ab"));
        assertEquals(64, RecoveryCodeUtil.hash(code).length());
        assertNotEquals(RecoveryCodeUtil.hash(code), code);
        assertFalse(RecoveryCodeUtil.hash(code).contains("-"));
    }
}
