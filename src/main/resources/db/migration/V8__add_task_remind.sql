-- V8: 站内提醒
-- task 加两个提醒时间列：
--   remind_at    提醒时刻，NULL = 没有提醒
--   reminded_at  已经发过通知的时刻，NULL = 还没发
-- 完成一次性任务、转循环、用户清空提醒时都会把 remind_at 置 NULL；
-- 已发行（reminded_at 非空）后刻意不清 remind_at，否则编辑弹窗回显空值，
-- 改标题会被"与旧值不同 + 已过去"卡死。
--
-- notification 表没有外键：任务删除后通知保留（快照语义），
-- 账号删除时由应用显式清理，90 天后统一清理。
--
-- 可重复执行：列和表都用 information_schema / IF NOT EXISTS 判断。

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND COLUMN_NAME = 'remind_at'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `task` ADD COLUMN `remind_at` DATETIME(3) DEFAULT NULL COMMENT ''提醒时刻，NULL=无提醒'' AFTER `repeat_anchor_date`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND COLUMN_NAME = 'reminded_at'
);
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `task` ADD COLUMN `reminded_at` DATETIME(3) DEFAULT NULL COMMENT ''已发出提醒的时刻，NULL=未发'' AFTER `remind_at`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'task'
      AND INDEX_NAME = 'idx_remind_at'
);
SET @ddl = IF(@idx_exists = 0,
    'ALTER TABLE `task` ADD KEY `idx_remind_at` (`remind_at`)',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS `notification` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`    BIGINT       NOT NULL COMMENT '接收用户',
    `task_id`    BIGINT       NULL COMMENT '关联任务；任务删除后保留快照',
    `type`       VARCHAR(32)  NOT NULL COMMENT 'TASK_REMIND / TASK_REMIND_MISSED',
    `title`      VARCHAR(200) NOT NULL COMMENT '通知标题',
    `content`    VARCHAR(500) NOT NULL COMMENT '通知正文',
    `dedup_key`  VARCHAR(128) NOT NULL COMMENT '去重键，同一提醒只发一次',
    `read_at`    DATETIME(3)  NULL COMMENT '已读时刻，NULL=未读',
    `created_at` DATETIME(3)  NOT NULL COMMENT '创建时刻，应用显式传入',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_dedup` (`user_id`, `dedup_key`),
    KEY `idx_user_unread` (`user_id`, `read_at`, `created_at`),
    KEY `idx_user_created` (`user_id`, `created_at`),
    KEY `idx_task` (`task_id`),
    KEY `idx_created` (`created_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT = '站内通知';
