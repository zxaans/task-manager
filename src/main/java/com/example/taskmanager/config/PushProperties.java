package com.example.taskmanager.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 站内提醒的外推配置
 *
 * 支撑三种渠道，用 type 切换，token 的含义随渠道变：
 *   pushplus   → 用户的 token（https://www.pushplus.plus）
 *   serverchan → SendKey（https://sct.ftqq.com）
 *   wecom      → 企业微信群机器人的 key（URL 里的 key 参数）
 *
 * 默认关闭。没配 token 也当关闭处理，避免启动后每轮扫描都白跑一次请求。
 */
@Data
@Component
@ConfigurationProperties(prefix = "notification.push")
public class PushProperties {

    /** 总开关 */
    private boolean enabled = false;

    /** 渠道：pushplus / serverchan / wecom */
    private String type = "pushplus";

    /** 各渠道的凭据，含义见类注释 */
    private String token = "";
}
