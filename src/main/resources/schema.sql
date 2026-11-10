-- 任务管理系统数据库初始化脚本
-- 执行顺序：1. 创建数据库 -> 2. 创建表 -> 3. 插入测试数据
--
-- 注意：本文件只是 V1 之前的历史初始结构，缺 user_id、周期字段、头像、refresh_token 等。
-- 完整结构 = 本文件 + src/main/resources/db/migration 下 V1 到 V7 按序执行，
-- 新环境直接照 AGENTS.md 的「怎么跑」走，不要只跑这一个文件。

-- 1. 创建数据库（如不存在）
CREATE DATABASE IF NOT EXISTS `task_manager` 
DEFAULT CHARACTER SET utf8mb4 
DEFAULT COLLATE utf8mb4_unicode_ci;

USE `task_manager`;

-- 2. 创建任务表
DROP TABLE IF EXISTS `task`;

CREATE TABLE `task` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '任务ID，主键自增',
    `title` VARCHAR(100) NOT NULL COMMENT '任务标题',
    `description` VARCHAR(500) DEFAULT NULL COMMENT '任务描述',
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '任务状态：0=待办，1=进行中，2=已完成',
    `priority` TINYINT NOT NULL DEFAULT 1 COMMENT '优先级：0=低，1=中，2=高',
    `create_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_status` (`status`),           -- 状态索引，加速状态筛选
    KEY `idx_create_time` (`create_time`)  -- 创建时间索引，加速倒序查询
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务表';

-- 3. 插入测试数据
INSERT INTO `task` (`title`, `description`, `status`, `priority`) VALUES
('学习 Spring Boot 基础', '完成 Spring Boot 官方教程入门部分', 0, 1),
('搭建 MyBatis 环境', '配置数据源、Mapper、实体类映射', 1, 2),
('实现 CRUD 接口', '完成任务的增删改查 RESTful API', 0, 1),
('编写单元测试', '为 Service 层编写单元测试，覆盖率 > 80%', 0, 0),
('配置 Swagger 文档', '集成 Knife4j 生成在线 API 文档', 2, 1),
('学习 MySQL 索引优化', '理解 B+ 树索引原理，掌握 explain 分析', 0, 2),
('复习 Java 并发编程', '线程池、锁、CAS、AQS 核心原理', 1, 2),
('准备面试八股文', '整理 Java、Spring、MySQL、Redis 高频面试题', 0, 2);

-- 4. 验证数据
SELECT * FROM `task` ORDER BY `create_time` DESC;