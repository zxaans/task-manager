-- V3: 用户 token 版本号
-- 用途：改密码、注销后让"旧 token"立刻失效。
--   JWT 里带 ver，鉴权时和库里的 token_version 比对，不一致就 401。
-- 可重复执行：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，
-- 先查 information_schema，列已存在就执行 SELECT 1。

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'sys_user'
      AND COLUMN_NAME = 'token_version'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `sys_user` ADD COLUMN `token_version` INT NOT NULL DEFAULT 0 COMMENT ''token 版本号，改密码或踢下线时 +1'' AFTER `status`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
