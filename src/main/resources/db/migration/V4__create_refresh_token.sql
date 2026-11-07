-- V4: refresh token 会话链
-- 设计：每次登录开一条 family；每次刷新在同一个 family 里插新行、把旧行 rotated_at 打上。
-- 单张票过期只拒绝这一张，不作废家族；家族绝对寿命到期才整链作废。
-- 可重复执行：CREATE TABLE IF NOT EXISTS。

CREATE TABLE IF NOT EXISTS `refresh_token` (
    `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`           BIGINT       NOT NULL COMMENT '所属用户',
    `token_hash`        CHAR(64)     NOT NULL COMMENT 'refresh token 的 SHA-256 十六进制',
    `family_id`         CHAR(36)     NOT NULL COMMENT '会话链 UUID',
    `created_at`        DATETIME(3)  NOT NULL COMMENT '签发时间，Java 传入',
    `expires_at`        DATETIME(3)  NOT NULL COMMENT '滑动过期时间',
    `family_expires_at` DATETIME(3)  NOT NULL COMMENT '家族绝对过期时间，轮换只复制',
    `rotated_at`        DATETIME(3)  NULL COMMENT '被轮换掉的时刻',
    `revoked_at`        DATETIME(3)  NULL COMMENT '作废时刻',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_token_hash` (`token_hash`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_family_id` (`family_id`),
    KEY `idx_expires_at` (`expires_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COMMENT = 'refresh token 会话链';
