package com.example.taskmanager.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class TokenHashUtilTest {

    @Test
    void sha256HexShouldMatchKnownVector() {
        // "abc" 的 SHA-256，用来钉死实现没有走错编码或换行
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                TokenHashUtil.sha256Hex("abc"));
    }

    @Test
    void sameTokenShouldProduceSameHashAndDifferentTokensDifferentHashes() {
        String a = TokenHashUtil.sha256Hex("token-a");
        String b = TokenHashUtil.sha256Hex("token-a");
        String c = TokenHashUtil.sha256Hex("token-b");

        assertEquals(a, b);
        assertNotEquals(a, c);
        assertEquals(64, a.length());
    }
}
