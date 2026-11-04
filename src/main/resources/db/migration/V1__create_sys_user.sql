-- 用户表迁移脚本（可重复执行）
-- 项目暂未接入 Flyway，这里先按 Flyway 的命名规范存放，当前需要手工执行：
--   mysql -uroot -p task_manager < src/main/resources/db/migration/V1__create_sys_user.sql
-- 可重放设计：建表用 IF NOT EXISTS，初始账号用 ON DUPLICATE KEY UPDATE，不会重复插入也不会报错。

CREATE TABLE IF NOT EXISTS `sys_user` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户ID，主键自增',
    `username` VARCHAR(50) NOT NULL COMMENT '登录名',
    `password_hash` VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希，绝不存明文',
    `nickname` VARCHAR(50) DEFAULT NULL COMMENT '显示昵称',
    `status` TINYINT NOT NULL DEFAULT 1 COMMENT '状态：0=禁用，1=启用',
    `create_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统用户表';

-- 初始管理员：admin / admin123
-- 仅用于本地练手，上线必须改密码；重复执行时不会覆盖已改过的密码
INSERT INTO `sys_user` (`username`, `password_hash`, `nickname`, `status`)
VALUES ('admin', '$2b$10$g1XbQXVGJPUXa4ynPCyygOdTluCLreU9uI3CVEgaGkaQEZW2sH0xG', '管理员', 1)
ON DUPLICATE KEY UPDATE `username` = VALUES(`username`);
