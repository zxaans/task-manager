-- V10: 用户角色、强制改密标记、恢复码
-- 可重复执行：先查 information_schema 再 PREPARE（MySQL 5.7 没有 ADD COLUMN IF NOT EXISTS）。
--
-- role                    0=普通用户，1=管理员；启动时由 ADMIN_USERNAME 提升
-- must_change_password    1=必须先改密码，管理员重置密码后置位
-- recovery_code_hash      恢复码的 SHA-256，明文永不落库；NULL=没有可用恢复码

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'sys_user'
      AND COLUMN_NAME = 'role'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `sys_user` ADD COLUMN `role` TINYINT NOT NULL DEFAULT 0 COMMENT ''角色：0=普通用户，1=管理员'' AFTER `status`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'sys_user'
      AND COLUMN_NAME = 'must_change_password'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `sys_user` ADD COLUMN `must_change_password` TINYINT NOT NULL DEFAULT 0 COMMENT ''1=必须先改密码才能用其他接口'' AFTER `role`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'sys_user'
      AND COLUMN_NAME = 'recovery_code_hash'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `sys_user` ADD COLUMN `recovery_code_hash` VARCHAR(64) DEFAULT NULL COMMENT ''恢复码 SHA-256，明文不落库'' AFTER `must_change_password`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
