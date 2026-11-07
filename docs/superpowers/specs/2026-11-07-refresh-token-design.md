# refresh token 设计（2026-11-07）

> 状态：已和老大逐段确认，待实现。
> 目标：access token 从 2 小时缩到 30 分钟，用 HttpOnly Cookie 里的 refresh token 续期；refresh 每次轮换，带重放检测和 10 秒并发宽限。

## 一、总体形状

- access token 仍是 JWT（HS256，`jti` / `username` / `ver`），有效期 30 分钟，放 `Authorization: Bearer`，前端存 localStorage。
- refresh token 是不透明随机串：32 字节 `SecureRandom`，Base64URL 编码，43 个字符。前端只拿到原串，存 HttpOnly Cookie；数据库只存 SHA-256 十六进制值。
- 会话链用 `family_id` 表示：每次登录/注册开一条新链，每次刷新在同一链里换新票；判到重放就把整条链作废。
- refresh 有效期 7 天，滑动续期：每次成功刷新重新往后推 7 天。
- 轮换宽限 10 秒：旧票换过之后 10 秒内再被使用，按并发刷新放行，不发 30013；超过 10 秒才判重放。
- refresh 状态存 MySQL，不用 Redis：Redis 重启会全员掉线，且现有测试用内存黑名单替身，不适合再塞会话状态。Redis 继续只负责 access token 的 jti 黑名单和登录限流。

## 二、数据模型

新迁移 `src/main/resources/db/migration/V4__create_refresh_token.sql`，可重复执行（`CREATE TABLE IF NOT EXISTS`）。

表 `refresh_token`：

| 列 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT PK AUTO_INCREMENT | 主键 |
| `user_id` | BIGINT NOT NULL | 所属用户 |
| `token_hash` | CHAR(64) NOT NULL | SHA-256 十六进制，唯一索引 `uk_token_hash` |
| `family_id` | CHAR(36) NOT NULL | 会话链 UUID，索引 `idx_family_id` |
| `created_at` | DATETIME NOT NULL | 签发时间，默认 CURRENT_TIMESTAMP |
| `expires_at` | DATETIME NOT NULL | 过期时间，索引 `idx_expires_at` 供清理任务用 |
| `rotated_at` | DATETIME NULL | 被轮换掉的时间；非空表示这张票已经换过新票 |
| `revoked_at` | DATETIME NULL | 作废时间；非空表示整张票不可用，家族作废时批量打上 |

`user_id` 建普通索引 `idx_user_id`，用于改密码/删号时整用户作废。不建外键：和 `task.user_id` 保持一致，删用户时由应用层同事务清理。

实体 `RefreshToken`，Mapper `RefreshTokenMapper`（MyBatis-Plus `BaseMapper` + XML 自定义 SQL）：

- `selectByHash(String tokenHash)`
- `markRotated(Long id, LocalDateTime rotatedAt)`
- `revokeFamily(String familyId)`
- `revokeAllByUserId(Long userId)`
- `deleteByUserId(Long userId)`
- `deleteExpired(LocalDateTime expiredBefore, LocalDateTime revokedBefore)`

## 三、签发、刷新与作废流程

### 签发（登录 / 注册 / 改密码换新）

1. 生成随机串，算 SHA-256。
2. 登录和注册新建 `family_id`；改密码时旧的链全部作废后再新建一条。
3. 插一行：`expires_at = now + 7 天`。
4. 控制器把原串写进 Cookie，响应体只返回 access token，**不返回 refresh 原串**。

### 刷新 `POST /api/auth/refresh`

白名单接口，不要求 access token。读 Cookie：

1. 没有 Cookie → 401 / 30012。
2. 按哈希查行：
   - 查不到 → 401 / 30012。
   - `revoked_at` 非空 → 401 / 30013。
   - `expires_at` 已过 → 401 / 30012。
3. 查用户：不存在、被禁用 → 作废整条 family，401 / 30001。
4. 轮换判断：
   - `rotated_at` 为空：正常轮换，旧行打 `rotated_at`，同 family 插新行，新 `expires_at = now + 7 天`。
   - `rotated_at` 距今 ≤ 10 秒：并发宽限，照样签发新行，不判重放。
   - `rotated_at` 距今 > 10 秒：`UPDATE refresh_token SET revoked_at = NOW() WHERE family_id = ? AND revoked_at IS NULL`，401 / 30013。
5. 成功返回和登录相同的结构，并写回新 Cookie；失败时除了 30001（用户没了），都顺手清 Cookie，别让前端抱着死票反复重试。

整个“查行 + 标记 + 插新行”放在一个事务里，避免两个请求同时轮换时把同一条旧票换出两张新票却不自知。宽限窗口内允许出现两张同时有效的票，这是有意的取舍，10 秒后旧票不再被接受。

### 注销 `POST /api/auth/logout`

现在的实现要求 access token 有效，过期后就注销不了，而 refresh Cookie 还活着，会出现“退出七天内又回来”的坑。改成：

- `/auth/logout` 进白名单，不再经过 `JwtAuthFilter`。
- 控制器自己看 `Authorization`：能解析就按 jti 拉黑（剩余 TTL 沿用现有逻辑）；已过期忽略；格式错误也忽略。
- 按 Cookie 作废整条 refresh family，清 Cookie，永远返回成功。

### 改密码 `PUT /api/auth/password`

1. 现有校验（旧密码、新旧不同）不变。
2. `token_version + 1` 后，先 `revokeAllByUserId`，其他设备的 refresh 全部失效。
3. 给当前设备新开一条 family，发新 Cookie，同时返回新 access token，当前设备无缝继续。

### 注销账号 `DELETE /api/auth/account`

删任务、删账号、`deleteByUserId` 删 refresh 记录放同一事务，控制器清 Cookie。

### 清理

`RefreshTokenCleanupTask` 每天 03:30 执行：删 `expires_at < now - 1 天` 或 `revoked_at < now - 7 天` 的行。应用启动类加 `@EnableScheduling`。测试上下文会一起加载调度器，但 cron 在凌晨，不干扰测试。

## 四、Cookie 与配置

Cookie 名 `taskflow-refresh`，属性：

- `HttpOnly`
- `SameSite=Strict`
- `Path=/api/auth`（只在认证接口上出现，不跟任务接口跑）
- `Max-Age=604800`（7 天，每次刷新重设）
- `Secure` 由 `jwt.refresh.cookie-secure` 控制，本地 HTTP 默认 `false`，生产开 `true`，文档写清

`JwtProperties` 新增：

```yaml
jwt:
  expiration-minutes: 30          # access token，原来是 120
  refresh:
    expiration-days: 7
    grace-seconds: 10
    cookie-name: taskflow-refresh
    cookie-secure: ${COOKIE_SECURE:false}
```

Cookie 的读写集中到 `RefreshTokenCookie` 组件，控制器不直接拼 `ResponseCookie`。

## 五、错误码

`Constants.ErrorCode` 新增：

- `REFRESH_TOKEN_INVALID = 30012`：refresh 缺失、查不到或已过期。
- `REFRESH_TOKEN_REUSED = 30013`：轮换后超过宽限期再次使用，整条链已作废。

认证相关的响应统一加 `Cache-Control: no-store`。日志只记 `userId` 和 `familyId`，不记原串和哈希。

## 六、前端行为

`static/js/api.js`：

1. `getToken()` 不再因为本地 `expiresAt` 过期就清会话；过期交给 401 触发刷新。
2. 新增模块级 `refreshPromise` 做单飞：同一页面多个请求同时 401，只发一次 `/auth/refresh`。
3. `request()` 遇到 401（且不是刷新请求本身、且未重试过）时先刷新，成功则用新 token 重放原请求一次；刷新失败才 `clearSession()` 并跳登录。
4. `refreshSession()` 成功后 `saveSession()`，把新 access token 和新的 `expiresAt` 写回 localStorage。
5. `getToken()` 返回空但用户可能只是 access 过期——登录页的 `isLoggedIn()` 仍按“本地有没有 token”判断；没有 token 就不自动刷新，避免退出后残留 Cookie 把页面又拉回工作台。
6. 退出登录调服务端接口，本地会话无论成败都清。

多标签页各有一份单飞 promise，跨标签的并发刷新由后端 10 秒宽限兜底。

## 七、测试

新增 `AuthRefreshTest`（MockMvc，沿用现有集成测试基础设施）：

1. 登录响应带 `Set-Cookie`，`HttpOnly` / `SameSite=Strict` / `Path=/api/auth` 正确。
2. 刷新成功：返回新 access token，Cookie 被替换，新 token 能访问 `/auth/me`。
3. 10 秒内旧 Cookie 再用一次仍成功（并发宽限）。
4. 用 JDBC 把旧行 `rotated_at` 改到 11 秒前，再用旧 Cookie → 401 / 30013；随后同 family 的最新票也失效（整链作废）。
5. 过期票：JDBC 把 `expires_at` 改到过去 → 401 / 30012。
6. 没有 Cookie → 401 / 30012。
7. 注销：清 Cookie 且 refresh 失效；即使 access token 已过期，注销仍返回成功。
8. 改密码：其他设备（先登录拿第二条链）的 refresh 失效，当前设备拿到新 Cookie 且能刷新。
9. 禁用用户后刷新 → 401 / 30001，整链作废。
10. 注销账号后 refresh 记录被删。

现有 64 条必须全绿。V4 迁移在干净库 `task_manager_verify` 上执行两次，确认可重复执行。

## 八、实现与提交顺序

1. **存储层**：V4 迁移、`RefreshToken` 实体、`RefreshTokenMapper` + XML、`RefreshTokenService`（签发/轮换/作废/哈希）、清理任务。跑测试。
2. **接口层**：`AuthSession` 内部返回体、`RefreshTokenCookie`、登录/注册种 Cookie、`/auth/refresh`、logout 白名单化、改密码/删号联动、错误码。跑测试。
3. **前端**：`api.js` 单飞刷新与 401 重放。浏览器实测。
4. **测试与文档**：`AuthRefreshTest`、`AGENTS.md` 进度与新配置说明、`.env.example` 补 `COOKIE_SECURE`。跑全量测试。

每步一个提交，提交信息写“为什么”。

## 九、明确不做

- 不做单会话模式：多设备各自一条 family，互不影响。
- 不做“记住我”延长 refresh：永远 7 天滑动。
- 不引入 CSRF token：同源部署 + `SameSite=Strict` 足够，项目没有跨域客户端。
- 不把 refresh 状态迁到 Redis：MySQL 更稳，Redis 继续只管黑名单和限流。
- 不做 refresh 接口限流：刷新需要有效随机串，猜中的成本远高于登录撞库；后面要加也挂在现有 `LoginAttemptService` 旁边。
