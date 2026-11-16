package com.example.taskmanager.mapper;

import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 用户表的列映射
 *
 * SysUserMapper.xml 是显式列清单：只加数据库列、忘了改 XML，role 和
 * must_change_password 会读成 null——强制改密静默失效、管理后台恒 403，
 * 而且不报错。这条测试就是盯这个。
 */
@SpringBootTest
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + SysUserRoleMappingTest.TEST_SECRET)
class SysUserRoleMappingTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    @Autowired
    private SysUserMapper sysUserMapper;

    @Test
    void insertShouldFillRoleDefaults() {
        SysUser user = SysUser.builder()
                .username("roletest" + Math.abs(System.nanoTime() % 100_000_000L))
                .passwordHash("not-a-real-hash")
                .nickname("映射测试")
                .status(1)
                .build();

        sysUserMapper.insert(user);

        SysUser loaded = sysUserMapper.selectById(user.getId());
        assertEquals(0, loaded.getRole(), "新用户默认是普通角色，不是 null");
        assertEquals(0, loaded.getMustChangePassword(), "新用户默认不强制改密，不是 null");
        assertNull(loaded.getRecoveryCodeHash(), "新用户没有恢复码");
    }
}
