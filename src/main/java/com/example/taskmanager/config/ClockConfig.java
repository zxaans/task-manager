package com.example.taskmanager.config;

import com.example.taskmanager.constant.Constants;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 统一时钟
 *
 * 提醒扫描、窗口计算都按 Asia/Shanghai 走同一个 Clock，
 * 测试将来要固定时间时直接换这个 Bean 就行，不用改业务代码。
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.system(Constants.Period.ZONE);
    }
}
