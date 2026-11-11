package com.example.taskmanager.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 注册准入配置
 *
 * 两个开关的组合语义：
 *   enabled=false                    → 注册接口一律拒绝（紧急制动）
 *   enabled=true + invite-code 为空  → 不校验，本地开发用
 *   enabled=true + invite-code 非空  → 必须带匹配的邀请码
 *
 * 邀请码就是自己写在 .env 里的一串随机字符，不走任何第三方服务，零成本。
 * 它不是密码，不用存哈希：泄露了改配置重启即可，没有账号数据损失。
 */
@Data
@Component
@ConfigurationProperties(prefix = "auth.register")
public class RegisterProperties {

    /** 是否允许注册；false 时整个注册接口拒绝 */
    private boolean enabled = true;

    /** 邀请码；为空表示不校验 */
    private String inviteCode = "";
}
