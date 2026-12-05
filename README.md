# TaskFlow · 任务管理系统

[![CI](https://github.com/zxaans/task-manager/actions/workflows/ci.yml/badge.svg)](https://github.com/zxaans/task-manager/actions/workflows/ci.yml)

一个用于学习与实战的 Java 后端项目：Spring Boot 3 + MyBatis-Plus + MySQL + Redis，覆盖任务管理、JWT 双 Token 鉴权、周期任务、站内提醒、管理后台，以及可观测性与压测。

## 功能

- **任务**：创建 / 查询 / 修改 / 删除、状态流转、分页筛选、状态统计
- **周期任务**：锚点 + 间隔计算窗口，支持循环任务与提前提醒
- **提醒**：站内通知 + PushPlus / Server酱 / 企业微信外推（默认关闭）
- **认证**：JWT 双 Token，access token 30 分钟，refresh token 走 HttpOnly Cookie 轮换
- **账号**：注册（可配邀请码）、改密、注销、一次性恢复码、强制改密
- **限流**：登录 / 二次验密 / 恢复码三套独立限流（用户名 + IP 双维度）
- **管理后台**：用户列表、重置密码、重置恢复码、禁用 / 启用
- **可观测性**：Actuator + Micrometer P95 / P99 指标，k6 压测脚本与基线
- **工程化**：11 个可重放迁移脚本、GitHub Actions CI、Nginx 部署演练

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 语言 | Java 17 |
| 框架 | Spring Boot 3.5、Spring MVC、spring-security-crypto |
| 持久层 | MyBatis-Plus 3.5、MySQL 5.7、Druid |
| 缓存 | Redis |
| 鉴权 | JWT（HS256）、HttpOnly Cookie |
| 文档 | SpringDoc OpenAPI |
| 测试 | JUnit 5、MockMvc、Surefire |
| 压测 | k6 |
| 构建 / 部署 | Maven、GitHub Actions、Nginx |

## 项目亮点

- **双 Token 鉴权**：access token 短时效 + refresh token 轮换，5 秒并发宽限、重放检测、家族作废；注销走 Redis 黑名单，改密用 `token_version` 让旧 token 整体失效。
- **数据隔离**：SQL 层强制 `user_id` 条件，越权统一返回「资源不存在」，并有多账号越权回归用例。
- **周期任务**：锚点 + 间隔纯函数计算窗口，不存「下次到期时间」，避免累积漂移。
- **提醒可靠性**：条件更新 + 唯一键保证「一条提醒只发一次」，单条事务独立执行，毒丸不阻塞整批。
- **可观测性**：Micrometer 分位指标 + k6 九组场景基线；拆解 SQL 定位两条全表扫描，加覆盖索引后列表 P95 96 → 24.4 ms、QPS 126 → 534。
- **测试**：263 条自动化测试全绿，覆盖认证、任务、周期、提醒、限流、并发等核心路径。
- **CI**：GitHub Actions 用 MySQL 5.7 容器跑全量测试，构建与测试环境隔离。

## 快速开始

### 环境

- JDK 17
- MySQL 5.7
- Redis
- Maven 3.8+

### 1. 建库

```bash
mysql -u root -p
CREATE DATABASE task_manager DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

依次执行 `src/main/resources/schema.sql` 和 `src/main/resources/db/migration/V*.sql`（按版本号顺序，迁移脚本可重复执行）。

### 2. 配置

```bash
cp .env.example .env
```

编辑 `.env`：

- `JWT_SECRET`：至少 32 字节，可用 `openssl rand -base64 48` 生成
- `DB_USERNAME` / `DB_PASSWORD`：数据库账号（建议单独建账号，不要用 root）
- `COOKIE_SECURE`：HTTPS 环境设为 `true`

### 3. 启动

```bash
mvn clean package
mvn spring-boot:run
```

应用默认监听 `http://localhost:8080/api`。

### 4. 测试

```bash
mvn test
```

测试默认连接 `task_manager_test` 库，与开发库隔离；初始化脚本见 `scripts/init-test-db.ps1`（Windows）。

## API

统一前缀 `/api`，统一响应体：

```json
{ "code": 0, "message": "success", "data": {} }
```

主要端点：

| 模块 | 端点 |
| --- | --- |
| 认证 | `POST /auth/register`、`POST /auth/login`、`POST /auth/refresh`、`POST /auth/logout` |
| 账号 | `GET /auth/me`、`POST /auth/recovery-code`、`POST /auth/recovery/reset` |
| 任务 | `GET/POST /tasks`、`GET/PUT/DELETE /tasks/{id}`、`PUT /tasks/{id}/status` |
| 统计 | `GET /tasks/statistics` |
| 管理 | `GET /admin/users`、`POST /admin/users/{id}/reset-password`、`PUT /admin/users/{id}/status` |

接口文档默认关闭，需要时设置 `SPRINGDOC_ENABLED=true`，访问 `/doc.html`。

## 目录结构

```
src/main/java/com/example/taskmanager/
├── config/        配置（MyBatis-Plus、密码策略、代理信任）
├── controller/    认证、任务、管理后台
├── service/       业务逻辑与 Redis 限流 / 黑名单
├── mapper/        MyBatis-Plus Mapper
├── entity/        数据库实体
├── dto/           请求 / 响应 DTO
├── filter/        JWT、安全响应头、请求体大小
├── component/     提醒扫描、Token 清理
└── common/        统一响应、异常处理
```

## 文档

- [`docs/学习日志.md`](docs/学习日志.md)：按知识点记录的实现过程与踩坑
- [`docs/现场实验手册.md`](docs/现场实验手册.md)：可复现的本地实验步骤
- [`docs/部署计划.md`](docs/部署计划.md)：Nginx + 公网部署与验证清单
- [`docs/superpowers/`](docs/superpowers/)：各模块的设计稿与实施计划

## License

[Unlicense](LICENSE)（公共领域）
