package com.example.taskmanager.service;

import com.example.taskmanager.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PasswordPolicyTest {

    private final PasswordPolicy policy = new PasswordPolicy();

    @Test
    void rejectsTooShort() {
        assertThrows(BusinessException.class, () -> policy.validate("abc123"));
    }

    @Test
    void rejectsLettersOnly() {
        assertThrows(BusinessException.class, () -> policy.validate("abcdefgh"));
    }

    @Test
    void rejectsDigitsOnly() {
        assertThrows(BusinessException.class, () -> policy.validate("12345678"));
    }

    @Test
    void rejectsCommonWeakPasswordIgnoringCase() {
        assertThrows(BusinessException.class, () -> policy.validate("Password1"));
        assertThrows(BusinessException.class, () -> policy.validate("ADMIN123"));
    }

    @Test
    void acceptsStrongEnough() {
        assertDoesNotThrow(() -> policy.validate("Str0ngPass"));
    }
}
