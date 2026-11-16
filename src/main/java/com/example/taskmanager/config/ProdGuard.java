package com.example.taskmanager.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Arrays;

/**
 * 生产环境的配置底线
 *
 * 开发默认值（注册开放、SQL 日志 DEBUG）在本地是方便，在公网是缺口。
 * 这里只在 prod profile 下检查：
 *   - 注册开放且没有邀请码 → 直接拒绝启动，和 COOKIE_SECURE 一样的强制逻辑
 *   - MyBatis 还在打 SQL 或参数 → error 告警，不阻断；它不影响功能，只是密码哈希
 *     和任务正文会进日志
 *
 * 告警不阻断是刻意的：日志级别不该导致服务起不来，但必须在启动时被看见。
 *
 * 另外每次启动无条件打一行配置摘要：上面这些防线全绑在 profile 名上，
 * 漏设 SPRING_PROFILES_ACTIVE=prod 时它们不会报错，只会一起静默失效。
 * 摘要那行是启动日志里唯一能当场看出「我到底跑在哪个环境」的地方。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProdGuard {

    private final Environment environment;
    private final RegisterProperties registerProperties;

    @Value("${mybatis-plus.configuration.log-impl:}")
    private String mybatisLogImpl;

    @Value("${logging.level.org.mybatis:}")
    private String mybatisLogLevel;

    @PostConstruct
    void check() {
        String[] profiles = environment.getActiveProfiles();
        boolean prod = Arrays.asList(profiles).contains("prod");
        boolean registerOpen = registerProperties.isEnabled();
        boolean inviteCodeSet = StringUtils.hasText(registerProperties.getInviteCode());
        boolean cookieSecure = Boolean.parseBoolean(
                environment.getProperty("jwt.refresh.cookie-secure", "false"));

        log.info("启动配置: {}", summarize(profiles, registerOpen, inviteCodeSet, cookieSecure));

        if (!prod) {
            return;
        }

        if (registerOpen && !inviteCodeSet) {
            throw new IllegalStateException(
                    "生产环境注册必须设置邀请码：REGISTER_INVITE_CODE 非空，或 REGISTER_ENABLED=false");
        }

        boolean loggingSql = mybatisLogImpl != null && mybatisLogImpl.contains("StdOutImpl");
        boolean debugLevel = "DEBUG".equalsIgnoreCase(mybatisLogLevel)
                || "TRACE".equalsIgnoreCase(mybatisLogLevel);
        if (loggingSql || debugLevel) {
            log.error("生产环境 MyBatis 仍在输出 SQL 和参数，密码哈希、任务正文会进日志；"
                    + "请设置 MYBATIS_LOG_IMPL=NoLoggingImpl 且 LOG_LEVEL_MYBATIS=WARN");
        }
    }

    /**
     * 启动摘要：单独抽成静态方法是为了让测试能断言内容，
     * 不用去解析日志输出。改字段时记得同步这里。
     */
    static String summarize(String[] profiles, boolean registerOpen,
                            boolean inviteCodeSet, boolean cookieSecure) {
        return "profiles=" + (profiles.length == 0 ? "(未设置)" : String.join(",", profiles))
                + ", 注册=" + (registerOpen ? "开放" : "关闭")
                + ", 邀请码=" + (inviteCodeSet ? "已设置" : "未设置")
                + ", cookie-secure=" + cookieSecure;
    }
}
