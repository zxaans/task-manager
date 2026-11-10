-- V6: 周期任务
-- 模型：起始日期（锚点）+ 区间天数，窗口首尾相接铺满时间轴；不设 next_due_at，不跑定时重置。
--   repeat_interval_days  NULL = 一次性任务；1 = 每天，7 = 每周，1-365 任意
--   repeat_anchor_date    首个窗口的第一天
-- 完成记录单独一张表：一个任务每个窗口最多一条，(task_id, period_start_date) 唯一。
-- 可重复执行：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，先查 information_schema 再 PREPARE。

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND COLUMN_NAME = 'repeat_interval_days'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `task` ADD COLUMN `repeat_interval_days` INT DEFAULT NULL COMMENT ''周期窗口天数，NULL=不循环，1-365'' AFTER `priority`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND COLUMN_NAME = 'repeat_anchor_date'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `task` ADD COLUMN `repeat_anchor_date` DATE DEFAULT NULL COMMENT ''周期起始日，首个窗口第一天'' AFTER `repeat_interval_days`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 外键：想用 ON DELETE CASCADE，但应用账号没有 REFERENCES 权限（也不该为这一件事去提权），
-- 改成应用层删干净：删任务/注销账号时先删这里的记录，两步在同一个事务里。
-- 唯一键 (task_id, period_start_date) 顺带承担按任务查的索引职责。
CREATE TABLE IF NOT EXISTS `task_completion` (
    `id`                BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    `task_id`           BIGINT      NOT NULL COMMENT '所属任务',
    `user_id`           BIGINT      NOT NULL COMMENT '所属用户，查询时不用回表',
    `period_start_date` DATE        NOT NULL COMMENT '本窗口起始日',
    `completed_at`      DATETIME    NOT NULL COMMENT '提交时刻，Asia/Shanghai',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_period` (`task_id`, `period_start_date`),
    KEY `idx_user_completed` (`user_id`, `completed_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT = '周期任务完成记录，一个任务每个窗口最多一条';
