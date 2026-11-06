package com.example.taskmanager.support;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 测试环境的初始 admin
 *
 * 生产迁移脚本已经不再插入默认账号，但现有测试大量依赖 admin / admin123
 * （TaskManagerApplicationTests 还把 admin 的 id=1 当成固定用户）。
 * 这里在测试上下文启动时补建一次：只在 username = 'admin' 不存在时插入，
 * 已经存在的账号原样保留，不会覆盖本机改过的密码。
 *
 * 显式写 id=1 是为了让 TaskManagerApplicationTests 的 TEST_USER_ID 继续成立；
 * 如果 id=1 已被别的账号占用，说明测试库不是干净的，直接让插入报错暴露问题。
 */
@TestConfiguration
public class TestAdminConfig {

    @Bean
    public ApplicationRunner testAdminInitializer(JdbcTemplate jdbcTemplate, PasswordEncoder passwordEncoder) {
        return args -> {
            Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sys_user WHERE username = 'admin'", Integer.class);
            if (exists != null && exists > 0) {
                return;
            }
            jdbcTemplate.update(
                    "INSERT INTO sys_user (id, username, password_hash, nickname, status, token_version) "
                            + "VALUES (1, 'admin', ?, '测试管理员', 1, 0)",
                    passwordEncoder.encode("admin123"));
        };
    }
}
