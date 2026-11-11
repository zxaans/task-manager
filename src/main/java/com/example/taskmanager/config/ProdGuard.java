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
        if (!Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
            return;
        }

        if (registerProperties.isEnabled() && !StringUtils.hasText(registerProperties.getInviteCode())) {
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
}
