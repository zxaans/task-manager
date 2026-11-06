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

-- 不再内置默认账号。
-- 旧版本在这里插入 admin / admin123，仓库公开就等于把登录口令一起送出去。
-- 新环境直接调 POST /api/auth/register 注册第一个账号即可（项目没有角色区分，先注册的就是普通用户）。
-- 测试环境的 admin 由 src/test/java/.../support/TestAdminConfig.java 在启动时补建，生产不加载。
