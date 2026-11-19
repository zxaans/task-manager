# MySQL 8 升级预演（2026-11-19）

> 目的：在不碰现有 5.7 的前提下，验证应用和全部迁移脚本能不能在 MySQL 8 上跑通。
> 结论：**能跑通**，263 条测试全绿；发现一个自写测试的缺陷，已修。

## 环境

| 项 | 值 |
| --- | --- |
| 现有库 | MySQL 5.7，3306，`task_manager` / `task_manager_test` / `task_manager_perf` |
| 预演库 | MySQL 8.0.28 Community，3307，`task_manager_8` |
| 来源 | 阿里云镜像 `mysql-8.0.28-winx64.zip`（211 MB，官网太慢） |
| 安装位置 | `D:\_agent\_shared\bin\mysql8\mysql-8.0.28-winx64` |
| 数据目录 | `D:\_agent\_shared\bin\mysql8\data` |

## 步骤

```powershell
$base = "D:\_agent\_shared\bin\mysql8\mysql-8.0.28-winx64"
$data = "D:\_agent\_shared\bin\mysql8\data"
$tmp  = "D:\_agent\_shared\bin\mysql8\tmp"

# 1. 初始化（root 无密码）
& "$base\bin\mysqld.exe" --initialize-insecure --basedir="$base" --datadir="$data" --tmpdir="$tmp" --console

# 2. 启动，独立端口
Start-Process "$base\bin\mysqld.exe" -ArgumentList "--basedir=$base","--datadir=$data","--port=3307","--tmpdir=$tmp","--console"

# 3. 导入结构（schema.sql 里的库名替换成 task_manager_8）
# 4. 按序 V1..V11
# 5. 用应用连 3307 跑全量测试
$env:TEST_DB_URL = "jdbc:mysql://localhost:3307/task_manager_8?..."
$env:DB_USERNAME = "root"
$env:DB_PASSWORD = ""
mvn test
```

## 结果

- schema 建表：成功，5 张表，字符集 `utf8mb4 / utf8mb4_unicode_ci`
- 迁移 V1..V11：全部成功，零错误
- 索引：`PRIMARY`、`idx_status`、`idx_create_time`、`idx_user_time`、`idx_remind_at`、`idx_user_repeat` 都在
- 全量测试：**263 条全绿**

## 发现的问题

**`DatabaseIsolationTest` 写死了库名**。它原来断言 `SELECT DATABASE()` 必须等于 `task_manager_test`，预演用 `task_manager_8` 就被挡住了。断言太死——它该拦的是「连回开发库」，不是「必须叫某个名字」。

已改成：库名不能是 `task_manager`，且必须以 `task_manager_` 开头。这样测试库、CI 库、预演库都能过，只有连回开发库才红。

## 没有验证的

- **8.4 LTS**：阿里云镜像没有 Windows 包，只验证了 8.0 系列。8.0 升 8.4 一般没有 schema 兼容问题，但驱动和连接参数建议再跑一次。
- **生产数据量**：预演库只有 schema 的 8 条演示数据，没有拿 20 万条的 perf 数据压过。
- **性能对比**：5.7 和 8.0 的 P95 差异没测，现有基线只在 5.7 上。
- **认证插件**：8.0 默认 `caching_sha2_password`，驱动 8.0.33 支持，但生产如果换更老的客户端要另配。

## 是否现在升级

**不升**。理由：
1. CI 和本地都还是 5.7，升生产要同步改 CI、文档、驱动，是一整轮活。
2. 项目没有真实用户，升级收益为零。
3. 真正的升级时机是「要上公网、要给外面的人用」那一刻，届时按这份预演走一遍即可。

预演实例现在还在 3307 跑着，不用的时候可以停掉：`Get-Process mysqld | Where-Object { $_.Path -like '*mysql8*' } | Stop-Process`。
