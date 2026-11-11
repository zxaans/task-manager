package com.example.taskmanager.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 生产配置底线的检查
 *
 * 注册开放又没有邀请码，在公网等于发传单请人来注册；这条必须硬拦，
 * 不能只靠部署时记得改 .env。
 */
class ProdGuardTest {

    private ProdGuard guard(boolean prod, boolean enabled, String inviteCode,
                            String logImpl, String logLevel) {
        MockEnvironment environment = new MockEnvironment();
        if (prod) {
            environment.setActiveProfiles("prod");
        }
        RegisterProperties register = new RegisterProperties();
        register.setEnabled(enabled);
        register.setInviteCode(inviteCode);

        ProdGuard guard = new ProdGuard(environment, register);
        ReflectionTestUtils.setField(guard, "mybatisLogImpl", logImpl);
        ReflectionTestUtils.setField(guard, "mybatisLogLevel", logLevel);
        return guard;
    }

    @Test
    void prodWithoutInviteCodeShouldFailFast() {
        assertThrows(IllegalStateException.class,
                () -> guard(true, true, "", "NoLoggingImpl", "WARN").check());
    }

    @Test
    void prodWithInviteCodeShouldPass() {
        assertDoesNotThrow(() ->
                guard(true, true, "tf-0123456789ab", "NoLoggingImpl", "WARN").check());
    }

    @Test
    void prodWithRegistrationDisabledShouldPass() {
        assertDoesNotThrow(() ->
                guard(true, false, "", "NoLoggingImpl", "WARN").check());
    }

    @Test
    void devShouldSkipAllChecks() {
        assertDoesNotThrow(() ->
                guard(false, true, "", "StdOutImpl", "DEBUG").check());
    }
}
