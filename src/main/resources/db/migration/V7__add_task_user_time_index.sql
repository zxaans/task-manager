-- V7: 任务列表查询的复合索引
-- 列表页主查询是 WHERE user_id = ? [AND status = ?] ORDER BY create_time DESC，
-- 只有 idx_user_id 单列时，过滤完还得对结果 filesort，任务一多就慢。
-- (user_id, create_time) 让"按用户过滤 + 按时间倒序"走同一个索引，顺序也省掉。
--
-- 可重复执行：MySQL 5.7 不支持 ADD/DROP INDEX IF NOT EXISTS，
-- 先查 information_schema.STATISTICS 再 PREPARE。
-- 顺序是"先建新、再删旧"，中间不会出现 user_id 没有索引的窗口。

SET @idx_exists = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND INDEX_NAME = 'idx_user_time'
);
SET @ddl = IF(@idx_exists = 0,
    'ALTER TABLE `task` ADD KEY `idx_user_time` (`user_id`, `create_time`)',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- idx_user_id 被新索引的最左前缀完全覆盖，留着只是多一份写放大
SET @idx_exists = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND INDEX_NAME = 'idx_user_id'
);
SET @ddl = IF(@idx_exists > 0,
    'ALTER TABLE `task` DROP INDEX `idx_user_id`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
