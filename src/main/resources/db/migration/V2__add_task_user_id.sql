-- V2: 任务归属到用户
-- 可重复执行：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，
-- 所以先查 information_schema，再决定执行 DDL 还是空操作。
-- 老数据默认归到 user_id = 1（初始 admin），不会丢。

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND COLUMN_NAME = 'user_id'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `task` ADD COLUMN `user_id` BIGINT NOT NULL DEFAULT 1 COMMENT ''所属用户ID'' AFTER `id`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND INDEX_NAME = 'idx_user_id'
);
SET @ddl = IF(@idx_exists = 0,
    'ALTER TABLE `task` ADD KEY `idx_user_id` (`user_id`)',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
