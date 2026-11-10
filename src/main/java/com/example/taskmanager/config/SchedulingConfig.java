package com.example.taskmanager.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 定时任务开关
 *
 * 目前只有 refresh token 老行清理一个任务，单独成类而不是挂在启动类上：
 * 将来测试要整体关掉调度时，加一行 exclude 就行，不用动 TaskManagerApplication。
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
