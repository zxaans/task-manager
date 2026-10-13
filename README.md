# Task Manager - 任务管理 API

> 基于 Spring Boot 2.7 + MyBatis-Plus + MySQL 的任务管理 RESTful API
> 适合作为 Java 后端学习练手项目、面试作品集项目

---

## 🚀 技术栈

| 组件 | 版本 | 说明 |
|------|------|------|
| Spring Boot | 2.7.18 | Web 框架，自动配置 |
| MyBatis-Plus | 3.5.3.1 | MyBatis 增强，分页、自动填充 |
| MyBatis | 2.3.1 | ORM 框架 |
| MySQL | 8.0.33 | 关系型数据库 |
| Druid | 1.2.20 | 高性能连接池，SQL 监控 |
| Lombok | 1.18.30 | 消除样板代码 |
| Swagger 3 / Knife4j | 3.0.0 / 4.4.0 | API 文档自动生成 |
| JDK | 17 | Java 版本 |

---

## 📁 项目结构

```
task-manager/
├── pom.xml                          # Maven 配置
├── src/
│   ├── main/
│   │   ├── java/
│   │   │   └── com/example/taskmanager/
│   │   │       ├── TaskManagerApplication.java    # 启动类
│   │   │       ├── config/
│   │   │       │   └── MyBatisPlusConfig.java     # MyBatis-Plus 配置
│   │   │       ├── constant/
│   │   │       │   └── Constants.java             # 系统常量
│   │   │       ├── exception/
│   │   │       │   ├── BusinessException.java     # 业务异常
│   │   │       │   └── GlobalExceptionHandler.java # 全局异常处理
│   │   │       ├── common/
│   │   │       │   ├── Result.java                # 统一响应格式
│   │   │       │   └── PageResult.java            # 分页响应格式
│   │   │       ├── entity/
│   │   │       │   └── Task.java                  # 任务实体
│   │   │       ├── mapper/
│   │   │       │   └── TaskMapper.java            # 数据访问接口
│   │   │       ├── service/
│   │   │       │   ├── TaskService.java           # 业务接口
│   │   │       │   └── impl/
│   │   │       │       └── TaskServiceImpl.java   # 业务实现
│   │   │       └── controller/
│   │   │           └── TaskController.java        # REST 控制器
│   │   └── resources/
│   │       ├── application.yml                    # 配置文件
│   │       ├── schema.sql                         # 数据库初始化脚本
│   │       └── mapper/
│   │           └── TaskMapper.xml                 # MyBatis SQL 映射
│   └── test/
│       └── java/
│           └── com/example/taskmanager/
│               └── TaskManagerApplicationTests.java # 集成测试
└── README.md
```

---

## 🛠️ 环境准备

### 1. 安装 JDK 17
```bash
# 验证安装
java -version
# 输出应包含 17.x.x
```

### 2. 安装 Maven 3.8+
```bash
# 验证安装
mvn -version
```

### 3. 安装 MySQL 8.0
```bash
# 创建数据库
mysql -u root -p
CREATE DATABASE task_manager DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

### 4. 修改配置文件
编辑 `src/main/resources/application.yml`：
```yaml
spring:
  datasource:
    username: root      # 你的 MySQL 用户名
    password: <REDACTED>    # 你的 MySQL 密码
```

---

## 🚀 运行项目

### 方式一：Maven 命令行
```bash
# 编译
mvn clean compile

# 运行
mvn spring-boot:run
```

### 方式二：IDEA 运行
1. 打开项目
2. 等待 Maven 导入依赖
3. 右键 `TaskManagerApplication.java` → Run

### 3. 验证启动
控制台输出：
```
Started TaskManagerApplication in xxx seconds
```

访问：`http://localhost:8080/api/tasks` 测试接口

---

## 📚 API 文档

启动后访问：

| 文档 | 地址 | 说明 |
|------|------|------|
| Swagger UI | http://localhost:8080/api/swagger-ui.html | 原生 Swagger UI |
| Knife4j | http://localhost:8080/api/doc.html | 增强版 UI，**推荐使用** |

---

## 📋 接口列表

### 任务管理

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/tasks` | 创建任务 |
| GET | `/api/tasks` | 分页查询列表 |
| GET | `/api/tasks/{id}` | 查询单个 |
| PUT | `/api/tasks/{id}` | 更新任务 |
| DELETE | `/api/tasks/{id}` | 删除任务 |
| PUT | `/api/tasks/{id}/status` | 更新状态 |
| GET | `/api/tasks/statistics` | 状态统计 |

### 请求示例

**创建任务**
```bash
curl -X POST http://localhost:8080/api/tasks \
  -H "Content-Type: application/json" \
  -d '{"title":"学习 Spring Boot","description":"完成官方教程","priority":1}'
```

**分页查询**
```bash
curl "http://localhost:8080/api/tasks?pageNum=1&pageSize=10&status=0"
```

**更新状态**
```bash
curl -X PUT "http://localhost:8080/api/tasks/1/status?status=1"
```

---

## 📦 响应格式

### 成功响应
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "id": 1,
    "title": "学习 Spring Boot",
    "description": "完成官方教程",
    "status": 0,
    "priority": 1,
    "createTime": "2026-10-13T10:00:00",
    "updateTime": "2026-10-13T10:00:00"
  }
}
```

### 失败响应
```json
{
  "code": 20001,
  "message": "任务不存在: 999",
  "data": null
}
```

### 分页响应
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "list": [...],
    "pageNum": 1,
    "pageSize": 10,
    "total": 25,
    "totalPages": 3,
    "hasNext": true,
    "hasPrev": false
  }
}
```

---

## 🗄️ 数据库设计

### 表结构
```sql
CREATE TABLE `task` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '任务ID',
    `title` VARCHAR(100) NOT NULL COMMENT '任务标题',
    `description` VARCHAR(500) DEFAULT NULL COMMENT '任务描述',
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '状态：0待办 1进行中 2已完成',
    `priority` TINYINT NOT NULL DEFAULT 1 COMMENT '优先级：0低 1中 2高',
    `create_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_status` (`status`),
    KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='任务表';
```

### 状态流转规则
```
待办(0) → 进行中(1) → 已完成(2)
```
- 仅允许正向流转
- 已完成不可变更
- 删除仅允许待办状态

---

## 🧪 运行测试

```bash
# 运行所有测试
mvn test

# 运行指定测试类
mvn test -Dtest=TaskManagerApplicationTests
```

测试覆盖：
- 创建/查询/更新/删除任务
- 状态流转合法性校验
- 分页查询
- 状态统计

---

## 🔧 常用命令

```bash
# 清理编译产物
mvn clean

# 编译打包（跳过测试）
mvn package -DskipTests

# 编译打包（运行测试）
mvn package

# 依赖树查看
mvn dependency:tree

# 检查依赖更新
mvn versions:display-dependency-updates
```

---

## 📝 学习路线建议

### 第 1 周：跑通项目
- [ ] 环境搭建、项目启动
- [ ] 理解项目分层架构
- [ ] 跑通所有接口

### 第 2 周：深入代码
- [ ] 理解分层架构：Controller → Service → Mapper
- [ ] 理解 MyBatis XML 映射
- [ ] 理解事务管理 @Transactional
- [ ] 理解全局异常处理

### 第 3 周：扩展功能
- [ ] 添加任务优先级排序
- [ ] 添加任务截止时间
- [ ] 添加任务标签/分类
- [ ] 集成 Redis 缓存

### 第 4 周：面试准备
- [ ] 能讲清项目架构设计
- [ ] 能讲清 MyBatis 执行流程
- [ ] 能讲清事务传播行为
- [ ] 能讲清分页插件原理

---

## ❓ 常见问题

### Q: 启动报错 `Communications link failure`
**A**: 检查 MySQL 是否启动、端口 3306 是否开放、用户名密码是否正确

### Q: 启动报错 `Table 'task_manager.task' doesn't exist`
**A**: 执行 `schema.sql` 初始化数据库，或检查数据库名是否为 `task_manager`

### Q: 端口 8080 被占用
**A**: 修改 `application.yml` 中的 `server.port`，或结束占用进程

### Q: Lombok 不生效
**A**: IDEA 安装 Lombok 插件，开启 Annotation Processing

---

## 📚 参考资料

- [Spring Boot 官方文档](https://spring.io/projects/spring-boot)
- [MyBatis-Plus 官方文档](https://baomidou.com/)
- [MySQL 8.0 官方文档](https://dev.mysql.com/doc/)
- [阿里巴巴 Java 开发手册](https://github.com/alibaba/p3c)

---

## 📄 许可证

MIT License - 可自由使用、修改、分发

---

> 💡 **提示**：这是一个学习型项目，代码包含详细中文注释，适合边跑边学。遇到不懂的地方，直接读注释、读源码、查文档。