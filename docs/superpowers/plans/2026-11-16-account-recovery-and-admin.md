# 账号恢复与管理后台 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.
> 本项目按 inline 方式执行（主会话直接做），因为任务之间共享大量上下文（设计稿、既有约定），派子代理的重新读文件成本高于收益。

**Goal:** 让登录系统具备完整的账号恢复链路（自助恢复码 + 管理员重置）和一个能重置密码的管理后台。

**Architecture:** 在 `sys_user` 上加三列（role / must_change_password / recovery_code_hash）；管理员身份由 `ADMIN_USERNAME` 启动时提升已存在账号；强制改密由 `JwtAuthFilter` 在版本校验后拦截；恢复码只存 SHA-256，用后作废；管理接口统一挂 `/admin/**`，由拦截器按数据库里的当前角色校验。

**Tech Stack:** Spring Boot 3.5.16 / MyBatis-Plus / MySQL 5.7 / Redis（限流）/ 原生 HTML+JS。

**设计稿：** `docs/superpowers/specs/2026-11-16-账号恢复与管理后台设计.md`（已过双模型审查）。

---

## 文件地图

| 文件 | 动作 | 责任 |
| --- | --- | --- |
| `src/main/resources/db/migration/V10__add_user_role_and_recovery.sql` | 新建 | 加三列，可重放 |
| `src/main/java/.../entity/SysUser.java` | 改 | 三个新字段 |
| `src/main/resources/mapper/SysUserMapper.xml` | 改 | resultMap / 两个 SELECT / insert 同步 |
| `src/main/java/.../constant/Constants.java` | 改 | UserRole、UserStatus.DISABLED、30018-30023 |
| `src/main/java/.../component/AdminBootstrap.java` | 新建 | 启动时按配置提升管理员 |
| `src/main/resources/application.yml` | 改 | `app.admin.username`、白名单三条 |
| `src/test/resources/application.properties` | 新建 | 覆盖 `app.admin.username=`，防 `.env` 污染测试 |
| `src/main/java/.../util/RecoveryCodeUtil.java` | 新建 | 生成 / 归一化 / 哈希 |
| `src/main/java/.../service/RecoveryAttemptService.java` | 新建 | fail-open 限流接口 |
| `src/main/java/.../service/impl/RedisRecoveryAttemptService.java` | 新建 | Redis 实现 |
| `src/main/java/.../dto/RegisterResponse.java` | 新建 | 继承 LoginResponse，多一个 recoveryCode |
| `src/main/java/.../controller/RecoveryController.java` | 新建 | 自助重置、重新生成 |
| `src/main/java/.../controller/AdminController.java` | 新建 | 用户列表、重置密码、重置恢复码、启用禁用 |
| `src/main/java/.../config/AdminInterceptor.java` + `WebConfig.java` | 新建 | `/admin/**` 角色校验，自己写 403 |
| `src/main/java/.../dto/admin/*.java` | 新建 | AdminUserView、ResetPasswordResponse 等 |
| `src/main/java/.../service/AdminService.java` + impl | 新建 | 业务编排 |
| `src/main/java/.../mapper/SysUserMapper.java` + XML | 改 | 新增：按 id 改角色、改密码并设标记、改密码并清标记、CAS 重置、分页查用户 |
| `src/main/resources/static/admin.html` + `js/admin.js` | 新建 | 管理后台 |
| `src/main/resources/static/recovery.html` + `js/recovery.js` | 新建 | 自助重置 |
| `src/main/resources/static/js/{api,auth,app}.js` | 改 | 新接口、恢复码弹窗、强制改密、菜单入口 |

---

## Task 1: V10 迁移 + 角色 + 引导

**Files:**
- Create: `src/main/resources/db/migration/V10__add_user_role_and_recovery.sql`
- Modify: `src/main/java/com/example/taskmanager/entity/SysUser.java`
- Modify: `src/main/resources/mapper/SysUserMapper.xml`
- Modify: `src/main/java/com/example/taskmanager/constant/Constants.java`
- Create: `src/main/java/com/example/taskmanager/component/AdminBootstrap.java`
- Modify: `src/main/resources/application.yml`
- Create: `src/test/resources/application.properties`
- Test: `src/test/java/com/example/taskmanager/config/AdminBootstrapTest.java`

- [ ] **Step 1: 写迁移脚本**

```sql
-- V10: 用户角色、强制改密标记、恢复码
-- 可重复执行：先查 information_schema 再 PREPARE（MySQL 5.7 无 ADD COLUMN IF NOT EXISTS）。

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'role');
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `sys_user` ADD COLUMN `role` TINYINT NOT NULL DEFAULT 0 COMMENT ''角色：0=普通用户，1=管理员'' AFTER `status`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'must_change_password');
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `sys_user` ADD COLUMN `must_change_password` TINYINT NOT NULL DEFAULT 0 COMMENT ''1=必须先改密码'' AFTER `role`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'recovery_code_hash');
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE `sys_user` ADD COLUMN `recovery_code_hash` VARCHAR(64) DEFAULT NULL COMMENT ''恢复码 SHA-256，明文不落库'' AFTER `must_change_password`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
```

- [ ] **Step 2: 执行两遍验证可重放**

Run: `mysql -uroot -p -D task_manager --default-character-set=utf8mb4 -e "source src\main\resources\db\migration\V10__add_user_role_and_recovery.sql"` 连跑两次
Expected: 两次 exit 0；`SHOW COLUMNS FROM sys_user` 有三列，默认值 0/0/NULL。

- [ ] **Step 3: 实体加字段**

`SysUser` 加：

```java
    /** 角色：0=普通用户，1=管理员。取值见 Constants.UserRole */
    @TableField("role")
    private Integer role;

    /** 1=必须先改密码才能用其他接口（管理员重置密码后置位） */
    @TableField("must_change_password")
    private Integer mustChangePassword;

    /** 恢复码的 SHA-256 十六进制；NULL 表示没有可用恢复码。明文永不落库 */
    @TableField("recovery_code_hash")
    private String recoveryCodeHash;
```

- [ ] **Step 4: XML 同步（不做这步字段恒为 null）**

`SysUserMapper.xml`：

```xml
<!-- resultMap 里加三行 -->
<result column="role" property="role" jdbcType="INTEGER"/>
<result column="must_change_password" property="mustChangePassword" jdbcType="INTEGER"/>
<result column="recovery_code_hash" property="recoveryCodeHash" jdbcType="VARCHAR"/>
```

两个 `SELECT` 的列清单换成：

```sql
SELECT id, username, password_hash, nickname, avatar, status, role,
       must_change_password, recovery_code_hash, token_version, create_time, update_time
```

`insert` 改成：

```sql
INSERT INTO sys_user (username, password_hash, nickname, status, role, must_change_password)
VALUES (#{username}, #{passwordHash}, #{nickname}, #{status},
        COALESCE(#{role}, 0), COALESCE(#{mustChangePassword}, 0))
```

- [ ] **Step 5: 常量**

`Constants` 加：

```java
    /** 用户角色：0=普通，1=管理员。与 sys_user.role 对应 */
    public static class UserRole {
        public static final int NORMAL = 0;
        public static final int ADMIN = 1;
    }
```

`UserStatus` 补 `public static final int DISABLED = 0;`

错误码区补：

```java
        public static final int MUST_CHANGE_PASSWORD = 30018;     // 需要先修改密码
        public static final int ADMIN_REQUIRED = 30019;           // 需要管理员权限
        public static final int RECOVERY_CODE_INVALID = 30020;    // 用户名或恢复码无效
        public static final int RECOVERY_RATE_LIMITED = 30021;    // 恢复码尝试次数过多
        public static final int ADMIN_SELF_ACTION = 30022;        // 不能对自己执行该操作
        public static final int USER_NOT_FOUND = 30023;           // 目标用户不存在
```

- [ ] **Step 6: 引导组件**

`AdminBootstrap`：

```java
@Slf4j
@Component
@RequiredArgsConstructor
@Order(1)
public class AdminBootstrap implements ApplicationRunner {

    private final SysUserMapper sysUserMapper;

    @Value("${app.admin.username:}")
    private String adminUsername;

    @Override
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(adminUsername)) {
            return;
        }
        String username = adminUsername.trim();
        SysUser user = sysUserMapper.selectByUsername(username);
        if (user == null) {
            throw new IllegalStateException(
                    "ADMIN_USERNAME 指向的账号不存在，请先注册该账号再配置管理员：" + username);
        }
        if (Integer.valueOf(Constants.UserRole.ADMIN).equals(user.getRole())) {
            log.info("管理员引导：{} 已经是管理员，跳过", username);
            return;
        }
        sysUserMapper.updateRole(user.getId(), Constants.UserRole.ADMIN);
        log.info("管理员引导：{} 提升为管理员", username);
    }
}
```

`SysUserMapper` 加 `int updateRole(@Param("id") Long id, @Param("role") Integer role);`，XML：

```xml
<update id="updateRole">
    UPDATE sys_user SET role = #{role} WHERE id = #{id}
</update>
```

- [ ] **Step 7: 配置与测试覆盖**

`application.yml` 加在 `app:` 下（若没有 `app:` 就新建）：

```yaml
app:
  admin:
    username: ${ADMIN_USERNAME:}    # 启动时把该账号提升为管理员，只提升不建号
```

新建 `src/test/resources/application.properties`：

```properties
app.admin.username=
```

- [ ] **Step 8: 测试**

`AdminBootstrapTest`：直接 new 组件、`ReflectionTestUtils` 注字段、mock mapper：

```java
class AdminBootstrapTest {
    // username 为空：不查库，不抛
    // 账号不存在：抛 IllegalStateException
    // 已是管理员：不调 updateRole
    // 普通用户：调 updateRole(id, 1)
}
```

再在 `TaskRepeatTest` 或新建 `SysUserMappingTest` 断言：插入一个用户后 `selectById` 的 `role` 是 0（不是 null）、`mustChangePassword` 是 0。

- [ ] **Step 9: 跑测试并提交**

Run: `D:\_agent\_shared\bin\wrappers\mvn.cmd -B clean test`
Expected: BUILD SUCCESS，228 + 新增用例全绿。

```bash
git add src/main/resources/db/migration/V10__add_user_role_and_recovery.sql \
        src/main/java/com/example/taskmanager/entity/SysUser.java \
        src/main/resources/mapper/SysUserMapper.xml \
        src/main/java/com/example/taskmanager/constant/Constants.java \
        src/main/java/com/example/taskmanager/component/AdminBootstrap.java \
        src/main/resources/application.yml src/test/resources/application.properties \
        src/test/java/com/example/taskmanager/config/AdminBootstrapTest.java
git commit -m "feat(auth): 用户角色与管理员引导，V10 迁移"
```

---

## Task 2: 恢复码链路

**Files:**
- Create: `src/main/java/.../util/RecoveryCodeUtil.java`
- Create: `src/main/java/.../service/RecoveryAttemptService.java` + `impl/RedisRecoveryAttemptService.java`
- Create: `src/main/java/.../dto/RegisterResponse.java`、`RecoveryResetRequest.java`、`RecoveryCodeRequest.java`
- Modify: `src/main/java/.../service/AuthService.java` + `impl/AuthServiceImpl.java`
- Modify: `src/main/java/.../controller/AuthController.java`
- Modify: `src/main/java/.../mapper/SysUserMapper.java` + XML
- Test: `RecoveryCodeTest`、`RecoveryCodeUtilTest`

- [ ] **Step 1: 工具类 + 单测**

`RecoveryCodeUtil`：字符集 `ABCDEFGHJKMNPQRSTUVWXYZ23456789`；`generate()` 用 `SecureRandom` 取 20 位、每 5 位拼 `-`；`normalize(raw)` 做 trim + 去 `-` + `toUpperCase(Locale.ROOT)`；`hash(code)` 返回 SHA-256 十六进制（复用 `TokenHashUtil` 的写法）。

单测：生成 1000 次长度都是 20（去连字符）、只含合法字符、两次不重复；`normalize("abcde-fghjk-23456-789ab")` 得到大写无连字符；哈希稳定。

- [ ] **Step 2: Mapper 三件事**

```java
/** 写新恢复码哈希（旧码直接覆盖） */
int updateRecoveryCodeHash(@Param("id") Long id, @Param("hash") String hash);

/** 自助重置：CAS，码对且未用过才生效 */
int resetPasswordByRecoveryCode(@Param("id") Long id,
                                @Param("hash") String hash,
                                @Param("passwordHash") String passwordHash);

/** 按用户名查 id + 哈希，登录前不需要完整实体 */
SysUser selectByUsername(...) 已有，直接用
```

XML 的 CAS UPDATE：

```xml
<update id="resetPasswordByRecoveryCode">
    UPDATE sys_user
    SET password_hash = #{passwordHash},
        token_version = token_version + 1,
        must_change_password = 0,
        recovery_code_hash = NULL
    WHERE id = #{id} AND recovery_code_hash = #{hash}
</update>
```

- [ ] **Step 3: fail-open 限流**

`RecoveryAttemptService` 接口：`boolean isBlocked(String username, String ip)`、`void recordFailure(String username, String ip)`、`void clear(String username)`。

`RedisRecoveryAttemptService`：key `auth:recovery:fail:{username}` 与 `auth:recovery:ip:{ip}`，TTL 15 分钟，用户名 5 次 / IP 20 次；**所有 Redis 调用 catch RuntimeException 后放行**；成功清 username key。配置项放 `auth.recovery.*`，默认值同登录限流。

- [ ] **Step 4: 注册返回恢复码**

`RegisterResponse extends LoginResponse`，加 `private String recoveryCode;`（`@Data @EqualsAndHashCode(callSuper = true)`）。

`AuthService.register` 返回类型从 `AuthSession` 改为新记录 `RegisterSession(AuthSession session, String recoveryCode)`；`AuthServiceImpl` 里生成码、`updateRecoveryCodeHash` 落哈希（与建号同事务）。

`AuthController.register` 组装：登录响应字段 + recoveryCode。

- [ ] **Step 5: 重新生成接口**

`POST /auth/recovery-code`，请求 `{password}`，先过 `UserPasswordVerifier`，再生成新码覆盖旧码，返回新码。**不提供任何读取已有码的路径。**

- [ ] **Step 6: 自助重置接口**

`POST /auth/recovery/reset`（匿名，进 `jwt.whitelist`）：

1. `recoveryAttemptService.isBlocked(username, ip)` → `30021`
2. 按用户名查用户；查不到也走一次假的哈希比较（保持耗时接近）→ `30020`
3. `normalize` 后哈希，与库里的比较（`MessageDigest.isEqual`）
4. `passwordPolicy.validate(newPassword)`
5. `resetPasswordByRecoveryCode`，影响行数 0 → `30020`
6. 同事务 `refreshTokenService.revokeAllForUser(userId)`
7. `attemptService.clear(username)`

失败路径 `recordFailure`。

- [ ] **Step 7: 测试并提交**

`RecoveryCodeTest` 覆盖设计稿 §10 的恢复码清单（注册返回码、哈希入库、用码重置、二次用码 30020、弱密码拒绝、限流、旧码失效）。

Run: `mvn -B clean test`，全绿后提交
`feat(auth): 恢复码自助重置，含 fail-open 限流与用后作废`。

---

## Task 3: 管理接口 + 强制改密

**Files:**
- Create: `controller/AdminController.java`、`config/AdminInterceptor.java`、`config/WebConfig.java`
- Create: `service/AdminService.java` + `impl/AdminServiceImpl.java`
- Create: `dto/admin/AdminUserView.java`、`ResetPasswordResponse.java`、`ResetRecoveryCodeResponse.java`、`UpdateUserStatusRequest.java`
- Modify: `mapper/SysUserMapper.java` + XML（分页、改状态、两条密码 SQL）
- Modify: `mapper/TaskMapper.java` + XML（按用户 id 集合统计任务数）
- Modify: `filter/JwtAuthFilter.java`（强制改密拦截 + role 属性）
- Modify: `filter/AuthCacheControlFilter.java`（`/admin/` 也 no-store）
- Test: `AdminApiTest`、`ForcePasswordChangeTest`

- [ ] **Step 1: 过滤器加两个能力**

认证通过后：

```java
request.setAttribute("role", user.getRole() == null ? Constants.UserRole.NORMAL : user.getRole());

if (Integer.valueOf(1).equals(user.getMustChangePassword()) && !isPasswordChangeAllowed(path)) {
    // 403 + 30018，用 writeError 自己写，别走全局异常（那边统一转 200）
    writeError(response, HttpStatus.FORBIDDEN, Constants.ErrorCode.MUST_CHANGE_PASSWORD,
            "请先修改密码");
    return;
}
```

`isPasswordChangeAllowed`：`PUT /auth/password`、`GET /auth/me`、`POST /auth/logout`。

- [ ] **Step 2: 拦截器**

`AdminInterceptor` 实现 `HandlerInterceptor`，`preHandle` 里读 `request.getAttribute("role")`，非 ADMIN 时自己写 403 + 30019（同样绕开全局异常）。`WebConfig` 注册到 `/admin/**`。

- [ ] **Step 3: Service 与 Mapper**

- `pageUsers(pageNum, pageSize, keyword, status)`：`LIMIT` 分页 + 总数；`taskCount` 走 `TaskMapper.countByUserIds(List<Long>)`（空集合直接返回空 Map，缺的补 0）。
- `resetPassword(targetId, operatorId)`：`ADMIN_SELF_ACTION` 拦截自己；目标不存在 `USER_NOT_FOUND`；生成临时密码（2 字母 + 2 数字 + 8 随机后洗牌，`PasswordPolicy` 兜底）；`updatePasswordAndForceChange`；`revokeAllForUser`；日志。
- `resetRecoveryCode(targetId)`：生成新码、`updateRecoveryCodeHash`、日志；允许对自己操作。
- `updateStatus(targetId, status, operatorId)`：自己 → `ADMIN_SELF_ACTION`；`status` 只认 0/1。

- [ ] **Step 4: Controller**

四个接口按设计稿 §4.2，`@Valid` 校验入参，统一 `Result`。

- [ ] **Step 5: 测试**

`AdminApiTest`：权限矩阵（401 / 403+30019 / 成功）、列表不带 hash、taskCount 正确且零任务补 0、禁用自己 30022、重置自己 30022、禁用后对方 401。
`ForcePasswordChangeTest`：重置后登录返回标记、旧 token 30009、旧 refresh cookie 401、其他接口 403/30018、改密后放行、改密成功清标记。

- [ ] **Step 6: 跑完提交**

`feat(admin): 管理后台接口与强制改密拦截`。

---

## Task 4: 前端三块 + 文档

**Files:**
- Create: `static/recovery.html`、`static/js/recovery.js`、`static/admin.html`、`static/js/admin.js`
- Modify: `static/js/api.js`（新接口、角色、强制改密状态）、`static/js/auth.js`（注册弹窗、忘记密码链接）、`static/js/app.js`（菜单入口、强制改密弹窗、启动时跳过轮询）、`static/index.html`（链接）
- Modify: `application.yml`（白名单 `/admin.html`、`/recovery.html`、`/auth/recovery/reset`）
- Modify: `AGENTS.md`、`README.md`

- [ ] **Step 1: api.js**

加 `auth.resetWithRecovery(body)`、`auth.regenerateRecoveryCode(body)`、`admin.*` 四个方法；`saveSession` 存 `role`、`mustChangePassword`；`getUser()` 带这两个字段。

- [ ] **Step 2: recovery.js**

表单校验（空值、密码策略同注册）、调用接口、统一错误提示、成功跳登录页。

- [ ] **Step 3: admin.js**

进页面先 `me()` 检查 role；列表渲染（用户名、昵称、状态、任务数、注册时间）；四个操作（重置密码弹窗显示临时密码 + 复制、重置恢复码、启用/禁用）；按钮请求中禁用。

- [ ] **Step 4: app.js 与 auth.js**

注册成功弹恢复码弹窗；用户菜单管理员入口；`mustChangePassword` 时打开不可关闭的改密弹窗，且跳过 `refreshAll` 与通知轮询。

- [ ] **Step 5: 浏览器实测**

按设计稿 §10 的前端部分走一遍：注册拿码 → 用码重置 → 新密码登录 → 管理员重置 → 强制改密 → 后台禁用/启用 → 非管理员访问 admin.html 被弹回。

- [ ] **Step 6: 文档 + 提交**

AGENTS 补「管理员引导」「强制改密」「后台边界」三条别破坏的约定；README 补管理后台与恢复码说明。

`feat(web): 恢复码页面、管理后台与强制改密`。

---

## 完成标准

- `mvn clean test` 全绿，新增用例覆盖设计稿 §10 全部条目
- 浏览器实测全通，无 console error
- AGENTS / README 与实际行为一致
- 四个提交，每个都能独立跑通
