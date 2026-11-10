-- V5: 用户预设头像
-- 只存预设标识（whale-1 … whale-6），NULL = 前端回退到昵称首字。
-- 不存用户上传的图片地址：上传涉及存储、审核和垃圾回收，是独立的一期。
-- 可重复执行：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，
-- 先查 information_schema，列已存在就执行 SELECT 1。

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'sys_user'
      AND COLUMN_NAME = 'avatar'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `sys_user` ADD COLUMN `avatar` VARCHAR(32) DEFAULT NULL COMMENT ''预设头像标识，NULL=用昵称首字'' AFTER `nickname`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
