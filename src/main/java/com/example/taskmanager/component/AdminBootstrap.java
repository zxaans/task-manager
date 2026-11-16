package com.example.taskmanager.component;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 管理员引导
 *
 * ADMIN_USERNAME 指向的账号在启动时被提升为管理员。只提升、不建号：
 * 仓库里永远没有初始密码，也不存在「配了这个变量就能拿到一个管理员账号」。
 *
 * 只提升不收回：把变量清空不会把权限降回去，避免手滑把唯一管理员降级。
 *
 * 账号不存在时直接启动失败：这类配置错误不能安静地忽略，否则线上会以为
 * 「配好了」，实际后台根本进不去。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(1)
public class AdminBootstrap implements ApplicationRunner {

    private final SysUserMapper sysUserMapper;

    @Value("${app.admin.username:}")
    private String adminUsername;

    @Override
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(adminUsername)) {
            return;
        }

        String username = adminUsername.trim();
        SysUser user = sysUserMapper.selectByUsername(username);
        if (user == null) {
            throw new IllegalStateException(
                    "ADMIN_USERNAME 指向的账号不存在，请先注册该账号再配置管理员：" + username);
        }

        if (Integer.valueOf(Constants.UserRole.ADMIN).equals(user.getRole())) {
            log.info("管理员引导：{} 已经是管理员，跳过", username);
            return;
        }

        sysUserMapper.updateRole(user.getId(), Constants.UserRole.ADMIN);
        log.info("管理员引导：{} 提升为管理员", username);
    }
}
