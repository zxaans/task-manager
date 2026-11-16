package com.example.taskmanager.config;

import com.example.taskmanager.component.AdminBootstrap;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 管理员引导的边界
 *
 * 这里守两条：
 *   - 变量为空时完全不动数据库（测试和没配管理员的环境都不该被影响）
 *   - 指向不存在的账号必须启动失败，否则线上会以为配好了、实际后台进不去
 */
class AdminBootstrapTest {

    private AdminBootstrap bootstrap(SysUserMapper mapper, String username) {
        AdminBootstrap bootstrap = new AdminBootstrap(mapper);
        ReflectionTestUtils.setField(bootstrap, "adminUsername", username);
        return bootstrap;
    }

    @Test
    void blankUsernameShouldDoNothing() {
        SysUserMapper mapper = mock(SysUserMapper.class);
        assertDoesNotThrow(() -> bootstrap(mapper, "   ").run(null));
        verifyNoInteractions(mapper);
    }

    @Test
    void missingAccountShouldFailFast() {
        SysUserMapper mapper = mock(SysUserMapper.class);
        when(mapper.selectByUsername("ghost")).thenReturn(null);
        assertThrows(IllegalStateException.class, () -> bootstrap(mapper, "ghost").run(null));
    }

    @Test
    void existingAdminShouldBeIdempotent() {
        SysUserMapper mapper = mock(SysUserMapper.class);
        when(mapper.selectByUsername("root")).thenReturn(
                SysUser.builder().id(7L).username("root").role(Constants.UserRole.ADMIN).build());

        assertDoesNotThrow(() -> bootstrap(mapper, "root").run(null));
        verify(mapper, never()).updateRole(anyLong(), anyInt());
    }

    @Test
    void normalUserShouldBePromoted() {
        SysUserMapper mapper = mock(SysUserMapper.class);
        when(mapper.selectByUsername("alice")).thenReturn(
                SysUser.builder().id(9L).username("alice").role(Constants.UserRole.NORMAL).build());

        bootstrap(mapper, "alice").run(null);
        verify(mapper).updateRole(9L, Constants.UserRole.ADMIN);
    }
}
