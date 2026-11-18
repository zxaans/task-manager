# perf 库专用建表脚本（MySQL 5.7）
#
# 为什么单独一份：src/main/resources/schema.sql 开头是 CREATE DATABASE task_manager
# 加 USE task_manager，中间还有 DROP TABLE IF EXISTS task，直接拿到 perf 库跑
# 会清掉开发库。这里只保留建表语句，去掉建库、USE、DROP 和演示数据。
#
# 用法（管理员账号）：
#   mysql -uroot -p --default-character-set=utf8mb4 task_manager_perf < schema-perf.sql
# 然后按序执行 src/main/resources/db/migration 下的 V1 ~ V10。

CREATE TABLE IF NOT EXISTS `task` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '任务ID，主键自增',
    `title` VARCHAR(100) NOT NULL COMMENT '任务标题',
    `description` VARCHAR(500) DEFAULT NULL COMMENT '任务描述',
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '任务状态：0=待办，1=进行中，2=已完成',
    `priority` TINYINT NOT NULL DEFAULT 1 COMMENT '优先级：0=低，1=中，2=高',
    `create_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_status` (`status`),
    KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务表';
