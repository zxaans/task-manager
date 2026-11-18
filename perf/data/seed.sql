# perf 库造数脚本（MySQL 5.7，20 万条任务 + 1003 个账号）
#
# 前置：task_manager_perf 库已建，且已按序跑完 schema-perf.sql 与 V1 ~ V10
# 用法（必须用管理员账号，TRUNCATE 需要 DROP 权限，应用账号只有 CRUD）：
#   mysql -uroot -p --default-character-set=utf8mb4 task_manager_perf < seed.sql
#
# 安全说明：压测账号统一复用 admin 账号的 bcrypt 串，口令是 admin123。
# 这是本机 perf 库专用的弱口令，绝不能让这个库连到公网。
#
# 数据集分布（合计 200,000 条任务 / 1003 个账号）：
#   perf_1        重型 A  20,000 条，无循环   -> S2 / S3
#   perf_2        重型 B  50,000 条，无循环   -> S3b（pageNum=500&pageSize=100）
#   perf_3        重型 C  20,000 条，其中 2,000 条循环 -> S5
#   perf_4~503    普通     500 人 x 200 条
#   perf_504~1003 轻量     500 人 x 20 条

SET NAMES utf8mb4;

# ---------- 1. 清空任务数据（不动 sys_user） ----------
TRUNCATE TABLE task_completion;
TRUNCATE TABLE task;

# ---------- 2. 账号 ----------
DELETE FROM sys_user WHERE username LIKE 'perf\_%';

# 数字序列：一次交叉连接生成 1..60000，避免逐行插入
DROP TABLE IF EXISTS perf_nums;
CREATE TABLE perf_nums (n INT PRIMARY KEY);
INSERT INTO perf_nums (n)
SELECT @r := @r + 1
FROM information_schema.columns a
JOIN information_schema.columns b
CROSS JOIN (SELECT @r := 0) init
LIMIT 60000;

INSERT INTO sys_user (username, password_hash, nickname, status, role, must_change_password, token_version, avatar)
SELECT CONCAT('perf_', n),
       '$2b$10$g1XbQXVGJPUXa4ynPCyygOdTluCLreU9uI3CVEgaGkaQEZW2sH0xG',
       CONCAT('压测用户', n), 1, 0, 0, 0, NULL
FROM perf_nums
WHERE n <= 1003;

# ---------- 3. 重型 A：20,000 条，无循环 ----------
SET @uid_a := (SELECT id FROM sys_user WHERE username = 'perf_1');

INSERT INTO task (user_id, title, description, status, priority, create_time, repeat_interval_days, repeat_anchor_date)
SELECT @uid_a,
       CONCAT('重型A任务 ', n),
       NULL,
       n % 3,
       n % 3,
       DATE_SUB(NOW(), INTERVAL (n % 180) DAY),
       NULL,
       NULL
FROM perf_nums
WHERE n <= 20000;

# ---------- 4. 重型 B：50,000 条，无循环（撑 pageNum=500&pageSize=100） ----------
SET @uid_b := (SELECT id FROM sys_user WHERE username = 'perf_2');

INSERT INTO task (user_id, title, description, status, priority, create_time, repeat_interval_days, repeat_anchor_date)
SELECT @uid_b,
       CONCAT('重型B任务 ', n),
       NULL,
       n % 3,
       n % 3,
       DATE_SUB(NOW(), INTERVAL (n % 180) DAY),
       NULL,
       NULL
FROM perf_nums
WHERE n <= 50000;

# ---------- 5. 重型 C：20,000 条，其中前 2,000 条是 7 天循环 ----------
SET @uid_c := (SELECT id FROM sys_user WHERE username = 'perf_3');

INSERT INTO task (user_id, title, description, status, priority, create_time, repeat_interval_days, repeat_anchor_date)
SELECT @uid_c,
       CONCAT('重型C任务 ', n),
       NULL,
       0,
       n % 3,
       DATE_SUB(NOW(), INTERVAL (n % 180) DAY),
       CASE WHEN n <= 2000 THEN 7 ELSE NULL END,
       CASE WHEN n <= 2000 THEN DATE_SUB(CURDATE(), INTERVAL 175 DAY) ELSE NULL END
FROM perf_nums
WHERE n <= 20000;

# ---------- 6. 普通用户 500 x 200 ----------
INSERT INTO task (user_id, title, description, status, priority, create_time, repeat_interval_days, repeat_anchor_date)
SELECT u.id,
       CONCAT('普通任务 ', n.n),
       NULL,
       n.n % 3,
       n.n % 3,
       DATE_SUB(NOW(), INTERVAL (n.n * 7 % 180) DAY),
       NULL,
       NULL
FROM sys_user u
JOIN perf_nums n ON n.n <= 200
WHERE CAST(SUBSTRING_INDEX(u.username, '_', -1) AS UNSIGNED) BETWEEN 4 AND 503;

# ---------- 7. 轻量用户 500 x 20 ----------
INSERT INTO task (user_id, title, description, status, priority, create_time, repeat_interval_days, repeat_anchor_date)
SELECT u.id,
       CONCAT('轻量任务 ', n.n),
       NULL,
       n.n % 3,
       n.n % 3,
       DATE_SUB(NOW(), INTERVAL (n.n * 9 % 180) DAY),
       NULL,
       NULL
FROM sys_user u
JOIN perf_nums n ON n.n <= 20
WHERE CAST(SUBSTRING_INDEX(u.username, '_', -1) AS UNSIGNED) BETWEEN 504 AND 1003;

# ---------- 8. 完成记录：循环任务按应用口径铺两个历史窗口 ----------
# period_start_date = anchor + floor(datediff(今天, anchor) / interval) * interval
# 这里 anchor 是 175 天前、interval 7，当前窗口序号是 25，往前铺 24、23 两个窗口
INSERT INTO task_completion (task_id, user_id, period_start_date, completed_at)
SELECT t.id,
       t.user_id,
       DATE_ADD(t.repeat_anchor_date, INTERVAL (25 - k.n) * t.repeat_interval_days DAY),
       DATE_SUB(NOW(), INTERVAL k.n * 7 DAY)
FROM task t
JOIN perf_nums k ON k.n <= 2
WHERE t.user_id = @uid_c
  AND t.repeat_interval_days IS NOT NULL;

# ---------- 9. 清理辅助表并统计信息（不 ANALYZE 的话两轮执行计划可能不同） ----------
DROP TABLE IF EXISTS perf_nums;

ANALYZE TABLE task;
ANALYZE TABLE task_completion;
ANALYZE TABLE sys_user;

# ---------- 10. 自检 ----------
SELECT '账号数' AS 指标, COUNT(*) AS 数值 FROM sys_user WHERE username LIKE 'perf\_%'
UNION ALL
SELECT '任务总数', COUNT(*) FROM task
UNION ALL
SELECT '完成记录', COUNT(*) FROM task_completion
UNION ALL
SELECT '循环任务', COUNT(*) FROM task WHERE repeat_interval_days IS NOT NULL;
