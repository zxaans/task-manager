# Task Manager · 任务管理 API

> Spring Boot 3.2.5 + MyBatis-Plus + MySQL 的任务管理 REST API。
> 个人学习项目：边学 Spring Boot 边把每一站的原理、真机实验和踩的坑记下来，代码带详细中文注释。
> 本仓库为私有仓库，需要看源码可以在面试时直接说一声，或者邮件联系。

---

## 技术栈（与 `pom.xml` 一一对应）

| 组件 | 版本 | 说明 |
|------|------|------|
| Spring Boot | 3.2.5 | starter-parent，JDK 17 基线 |
| JDK | 17 | `maven.compiler` 目标版本 |
| MyBatis-Plus | 3.5.5 | 用 `mybatis-plus-spring-boot3-starter`（SB3 专用） |
| MyBatis | 随 MyBatis-Plus 传递 | XML 映射 + 注解 |
| MySQL | 服务端 5.7；驱动 `mysql-connector-j` 8.0.33 | 驱动版本 ≠ 数据库版本 |
| Druid | 1.2.23 | 用 `druid-spring-boot-3-starter`，开启 wall 防火墙 |
| springdoc-openapi | 2.3.0 | 替代 Springfox，UI 用 `springdoc-openapi-starter-webmvc-ui` |
| Lombok | 1.18.32 | 少写 getter/setter/构造器 |
| Spring Validation | BOM 管理 | `@Validated` 参数校验 |
| Spring Actuator | BOM 管理 | 健康检查 |
| Knife4j | 已注释，未启用 | Maven 仓库版本问题，暂用 springdoc 原生 UI |

---

## 快速开始

### 1. 环境

- JDK 17
- MySQL 5.7（本地 3306）
- Maven 3.6+（或者直接用 IDEA 自带的 Maven）

### 2. 建库建表

```bash
mysql -u root -p
CREATE DATABASE task_manager DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

建表脚本在 `src/main/resources/schema.sql`，可以直接执行，也可以启动后按报错提示补。

**跑测试前还要建一个独立的测试库**，一条命令搞定（会提示输入 root 密码）：

```powershell
.\scripts\init-test-db.ps1
```

它会建 `task_manager_test`、给应用账号授权、按序执行 `schema.sql` 与 `V1..V11`。测试连的是这个库，不是开发库——两边的数据互不影响。

### 3. 改配置

编辑 `src/main/resources/application.yml`，把 `spring.datasource.username` / `password` 换成自己的，其余默认即可：

- 端口：`8080`
- 统一前缀：`/api`（`server.servlet.context-path`）
- 连接池：Druid，已开 `wall` 防火墙（线上 SQL 里别用 `--` 注释，会被拦）

### 4. 运行

```bash
mvn clean compile
mvn spring-boot:run
```

或者 IDEA 里直接跑 `TaskManagerApplication`。启动成功后随便调一下：

```bash
curl "http://localhost:8080/api/tasks?pageNum=1&pageSize=10"
```

---

## API 文档

springdoc 默认地址（注意路径里是 `index.html`，不是 `swagger-ui.html`）：

| 用途 | 地址 |
|------|------|
| Swagger UI | `http://localhost:8080/api/swagger-ui/index.html` |
| OpenAPI JSON | `http://localhost:8080/api/v3/api-docs` |
| 健康检查 | `http://localhost:8080/api/actuator/health` |

> 旧的 `/api/swagger-ui.html` 在 SB3 + springdoc 下会 404（本项目实测返回过 500 + 19999），别再用那个地址。

---

## 接口列表

统一前缀 `/api`，Controller 上写的是 `/tasks`：

### 认证与账号

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/auth/register` | 注册，响应里带一次性恢复码 |
| POST | `/api/auth/login` | 登录 |
| POST | `/api/auth/refresh` | 用 HttpOnly Cookie 换新 token |
| POST | `/api/auth/logout` | 退出，作废 refresh 链 |
| GET | `/api/auth/me` | 当前用户（含 `role`、`mustChangePassword`） |
| POST | `/api/auth/recovery/reset` | 用恢复码重置密码（匿名） |
| POST | `/api/auth/recovery-code` | 重新生成恢复码（要验当前密码） |

### 管理后台

需要管理员权限（`ADMIN_USERNAME` 指向的账号在启动时被提升）；非管理员返回 `403 + 30019`。

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/admin/users` | 用户列表（`pageNum`/`pageSize`/`keyword`/`status`） |
| POST | `/api/admin/users/{id}/reset-password` | 返回一次性临时密码，对方下次登录必须改密 |
| POST | `/api/admin/users/{id}/reset-recovery-code` | 返回一次性新恢复码 |
| PUT | `/api/admin/users/{id}/status` | 启用 / 禁用 |

### 任务

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/tasks` | 创建任务 |
| GET | `/api/tasks` | 分页查询（`pageNum`/`pageSize`/`status`） |
| GET | `/api/tasks/{id}` | 查询单个 |
| PUT | `/api/tasks/{id}` | 更新任务 |
| DELETE | `/api/tasks/{id}` | 删除任务 |
| PUT | `/api/tasks/{id}/status` | 更新状态 |
| GET | `/api/tasks/statistics` | 各状态数量统计 |

示例：

```bash
curl -X POST http://localhost:8080/api/tasks \
  -H "Content-Type: application/json" \
  -d '{"title":"学习 MyBatis-Plus","description":"看完分页插件源码","priority":1}'

curl "http://localhost:8080/api/tasks?pageNum=1&pageSize=10&status=0"

curl -X PUT "http://localhost:8080/api/tasks/1/status?status=1"
```

---

## 响应格式与错误码

成功（HTTP 200）：

```json
{ "code": 0, "message": "success", "data": { } }
```

失败（HTTP 200，业务错误靠 code 区分；未知异常才走 500）：

```json
{ "code": 20001, "message": "任务不存在: 999", "data": null }
```

| code | 含义 |
|------|------|
| 0 | 成功 |
| 10001 | 参数校验失败 |
| 10002 | 资源不存在 |
| 19999 | 系统内部错误（兜底） |
| 20001 | 任务不存在 |
| 20002 | 任务状态非法 |
| 20003 | 任务标题不能为空 |

---

## 数据库与状态机

表结构见 `src/main/resources/schema.sql`：`task` 表，`status` 用 `TINYINT`（0 待办 / 1 进行中 / 2 已完成），`priority` 用 `TINYINT`（0 低 / 1 中 / 2 高），`status` 和 `create_time` 建了索引。

状态流转规则（代码里由 `canStart()` 之类的领域方法兜着）：

- 只能正向：待办(0) → 进行中(1) → 已完成(2)
- 不能跨级，也不能倒退
- 已完成为终态，不能再改
- 只有待办状态的任务允许删除

---

## 测试

`src/test/java/.../TaskManagerApplicationTests.java` 里是 8 个集成测试方法，直接连本地 MySQL 跑，所以要先建库建表：

```
testCreateTask / testGetTaskById / testUpdateTask / testStatusTransition
testDeleteTask / testPageQuery / testStatusStatistics / testMapperDirect
```

```bash
mvn test
mvn test -Dtest=TaskManagerApplicationTests
```

`testStatusTransition` 覆盖正向、跨级、倒退三种情况；`testMapperDirect` 是绕过 Service 直接验证 Mapper 的对照实验。

---

## 项目结构

```
task-manager/
├── pom.xml
├── docs/                              # 学习过程文档（见下方「学习文档」）
│   ├── 学习日志.md
│   ├── 现场实验手册.md
│   └── 面试题整理.md                  # 本地保留，已 gitignore
├── src/
│   ├── main/
│   │   ├── java/com/example/taskmanager/
│   │   │   ├── TaskManagerApplication.java
│   │   │   ├── common/        Result、PageResult
│   │   │   ├── config/        MyBatisPlusConfig
│   │   │   ├── constant/      Constants（状态、错误码）
│   │   │   ├── controller/    TaskController
│   │   │   ├── entity/        Task
│   │   │   ├── exception/     BusinessException、GlobalExceptionHandler
│   │   │   ├── mapper/        TaskMapper
│   │   │   └── service/       TaskService、impl/TaskServiceImpl
│   │   └── resources/
│   │       ├── application.yml
│   │       ├── schema.sql
│   │       └── mapper/TaskMapper.xml
│   └── test/java/com/example/taskmanager/
│       └── TaskManagerApplicationTests.java
└── README.md
```

---

## 学习文档

- [`docs/学习日志.md`](docs/学习日志.md) —— 7 站的完整学习记录，每站一张原理图和错题本
- [`docs/现场实验手册.md`](docs/现场实验手册.md) —— 真机实验：掐 mapper-locations、分页两条 SQL、not_null 静默跳过、Bean 生命周期 13 步、AOP 代理位置、Druid wall 实测
- `docs/面试题整理.md` —— 只留本地，没进仓库（`.gitignore` 里挡着），面试前自己翻

---

## 踩坑记录

1. **starter 用错版本会报 `factoryBeanObjectType`**：SB2 专用的 `mybatis-plus-boot-starter` 会带 `mybatis-spring 2.1.2`，和 Spring 6.1 不兼容；必须换 `mybatis-plus-spring-boot3-starter`，Druid 同理换 `druid-spring-boot-3-starter`。
2. **Druid wall 拦注释**：SQL 里的 `--` 注释会被 `comment not allow` 拦下，还会连带吃掉后面的 `LIMIT`（分页失效）甚至 `WHERE`（险些全表更新）。统一改用 `<!-- -->`。
3. **Swagger 地址换了**：SB3 + springdoc 是 `/swagger-ui/index.html`，旧地址 404/500。
4. **Knife4j 没启用**：依赖注释着，原因在 `pom.xml` 里写着（Maven 仓库版本问题），等版本理顺再开。

---

## 许可证

MIT License，见 `LICENSE`。
