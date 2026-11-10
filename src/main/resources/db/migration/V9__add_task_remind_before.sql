-- V9: 循环任务提前提醒
-- 只对循环任务有效：在「下次重置前 N 分钟」提醒，NULL = 不提醒。
-- 与一次性任务的 remind_at 互斥，两者不会同时有值。
-- 上限 7 天（10080 分钟），且不能超过任务自己的区间长度（应用层校验）。
--
-- 可重复执行：先查 information_schema 再 PREPARE。

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND COLUMN_NAME = 'remind_before_minutes'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `task` ADD COLUMN `remind_before_minutes` INT DEFAULT NULL COMMENT ''循环任务在下次重置前多少分钟提醒，NULL=不提醒'' AFTER `reminded_at`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
