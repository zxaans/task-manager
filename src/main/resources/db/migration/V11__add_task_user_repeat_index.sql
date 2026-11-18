-- V11: computeBuckets 的两条查询走覆盖索引
--
-- 压测实测（perf 库，两万条的重型用户）：
--   selectRepeatTasks     10.8ms   扫全表判断 repeat_interval_days IS NOT NULL
--   countOneOffByStatus   14.4ms   扫全表 GROUP BY status
-- 两条合计 25ms，占单请求 46ms 的一半以上；而主查询只要 0.14ms。
--
-- 零循环用户上 selectRepeatTasks 一行都不返回，仍然要扫完整两万行。
-- (user_id, repeat_interval_days, status) 让第一条命中范围直接空返回，
-- 第二条变成覆盖索引不回表。
--
-- 可重复执行：MySQL 5.7 不支持 ADD INDEX IF NOT EXISTS，先查 information_schema 再 PREPARE。

SET @idx_exists = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND INDEX_NAME = 'idx_user_repeat'
);
SET @ddl = IF(@idx_exists = 0,
    'ALTER TABLE `task` ADD KEY `idx_user_repeat` (`user_id`, `repeat_interval_days`, `status`)',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
