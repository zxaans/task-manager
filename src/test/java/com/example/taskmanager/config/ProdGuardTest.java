package com.example.taskmanager.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    /* ---------------- 启动摘要 ---------------- */

    @Test
    void summaryShouldExposeProfileAndRegisterState() {
        String line = ProdGuard.summarize(new String[]{"prod"}, true, false, true);
        assertTrue(line.contains("profiles=prod"));
        assertTrue(line.contains("注册=开放"));
        assertTrue(line.contains("邀请码=未设置"));
        assertTrue(line.contains("cookie-secure=true"));
    }

    /**
     * 漏设 profile 是最容易发生也最安静的失误：所有 prod 防线一起失效，
     * 只要摘要里还写着「未设置」，看日志的人就能当场发现。
     */
    @Test
    void summaryShouldMarkMissingProfile() {
        String line = ProdGuard.summarize(new String[0], false, true, false);
        assertTrue(line.contains("profiles=(未设置)"));
        assertTrue(line.contains("注册=关闭"));
        assertTrue(line.contains("邀请码=已设置"));
    }
}
