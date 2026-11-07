# refresh token 设计（2026-11-07，评审修订版）

> 状态：已按评审意见修订，待老大确认后进入实现。
> 目标：access token 从 2 小时缩到 30 分钟，用 HttpOnly Cookie 里的 refresh token 续期；refresh 每次轮换，带重放检测、10 秒并发宽限和 30 天家族绝对寿命。

## 一、总体形状

- access token 仍是 JWT（HS256，`jti` / `username` / `ver`），有效期 30 分钟，放 `Authorization: Bearer`，前端存 localStorage。
- refresh token 是不透明随机串：32 字节 `SecureRandom`，Base64URL 编码，43 个字符。前端只拿到原串，存 HttpOnly Cookie；数据库只存 SHA-256 十六进制值。
- 会话链用 `family_id` 表示：每次登录/注册开一条新链，每次刷新在同一链里换新票；判到重放就把整条链作废。
- refresh 有效期 7 天，滑动续期；同时整条 family 有 30 天绝对寿命，从登录那一刻算，刷新不延长。
- 轮换宽限 10 秒。宽限期内旧票再次使用时，**返回已经签发的那张新票**，不再签发分支票；这样既兜住多标签页并发，也不会给重放检测开后门。
- refresh 状态存 MySQL，不用 Redis 存会话：Redis 重启不会让人掉线。Redis 只多承担一件事——宽限期 10 秒内暂存“这条 family 当前最新的 refresh 原串”，过期自动消失，不改变“会话状态在 MySQL”的定位。
- 时间统一用 Java 侧的 `LocalDateTime.now()`，所有 SQL 时间参数都由 Java 传入，不使用 SQL `NOW()`。字段用 `DATETIME(3)`，避免秒级截断影响 10 秒判断。多实例部署的时钟漂移不在本期范围，文档写清假设。

## 二、数据模型

新迁移 `src/main/resources/db/migration/V4__create_refresh_token.sql`，可重复执行（`CREATE TABLE IF NOT EXISTS`）。

表 `refresh_token`：

| 列 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT PK AUTO_INCREMENT | 主键 |
| `user_id` | BIGINT NOT NULL | 所属用户，索引 `idx_user_id` |
| `token_hash` | CHAR(64) NOT NULL | SHA-256 十六进制，唯一索引 `uk_token_hash` |
| `family_id` | CHAR(36) NOT NULL | 会话链 UUID，索引 `idx_family_id` |
| `created_at` | DATETIME(3) NOT NULL | 签发时间，由 Java 传入 |
| `expires_at` | DATETIME(3) NOT NULL | 滑动过期时间，索引 `idx_expires_at` |
| `family_expires_at` | DATETIME(3) NOT NULL | 家族绝对过期时间，登录时定为 +30 天，轮换只复制不延长 |
| `rotated_at` | DATETIME(3) NULL | 被轮换掉的时刻；非空表示这张票已经换过新票 |
| `revoked_at` | DATETIME(3) NULL | 作废时刻；非空表示整张票不可用 |

不建外键：和 `task.user_id` 保持一致，删用户时由应用层同事务清理。

实体 `RefreshToken`，Mapper `RefreshTokenMapper`（MyBatis-Plus `BaseMapper` + XML）：

- `selectByHashForUpdate(String tokenHash)`：`SELECT ... FOR UPDATE`，刷新事务的第一条语句。
- `markRotated(Long id, LocalDateTime rotatedAt)`：`UPDATE ... SET rotated_at = ? WHERE id = ? AND rotated_at IS NULL`，返回影响行数。
- `revokeFamily(String familyId, LocalDateTime revokedAt)`。
- `revokeAllByUserId(Long userId, LocalDateTime revokedAt)`。
- `deleteByUserId(Long userId)`。
- `deleteStaleByUserId(Long userId, LocalDateTime expiredBefore, LocalDateTime revokedBefore)`。

## 三、并发与轮换

评审指出的问题成立：MySQL 5.7 默认 REPEATABLE READ（已在本机实测），普通 `SELECT` 是快照读，两个并发事务都能看到 `rotated_at IS NULL`，光靠事务不会互斥。这里用双保险：

1. 刷新事务第一条语句就是 `selectByHashForUpdate`，按唯一索引锁住这一行；同一张票的第二个请求会阻塞到第一个提交。
2. 轮换时仍然执行 `markRotated(id, now)` 的条件更新并检查影响行数；为 0 说明状态已被别的请求改掉，转入宽限/重放分支。

### 刷新 `POST /api/auth/refresh`

白名单接口，不要求 access token。读 Cookie：

1. 没有 Cookie → 401 / 30012，清 Cookie。
2. `selectByHashForUpdate` 查行，查不到 → 401 / 30012，清 Cookie。
3. 查用户：不存在或被禁用 → 作废整条 family，401 / 30001，清 Cookie。
4. `expires_at` 或 `family_expires_at` 已过 → 作废整条 family，401 / 30014，清 Cookie。
5. `revoked_at` 非空 → 401 / 30014，清 Cookie。
6. 轮换分支：
   - `rotated_at` 为空：条件更新旧行 `rotated_at = now`（影响行数必须为 1），同 family 插新行（`expires_at = now + 7 天`，`family_expires_at` 照抄），把新原串写进 Redis 宽限缓存（key 用 `family_id`，TTL = 10 秒），返回新 Cookie。
   - `rotated_at` 距 `now` ≤ 10 秒：从宽限缓存取该 family 当前最新的原串；取到就直接返回同一张票，**不再插行**；取不到（Redis 挂了或 key 已淘汰）→ 401 / 30012，清 Cookie，但不作废 family，避免误伤其他标签页。
   - `rotated_at` 距 `now` > 10 秒：作废整条 family，401 / 30013，清 Cookie，并打 WARN 日志（userId、familyId，不记原串和哈希）。

宽限缓存是 10 秒的“交接缓冲”，不是会话存储：它只存当前最新的 refresh 原串，TTL 极短，登出/改密/家族作废时顺手删掉。Redis 不可用时，正常轮换仍能完成，只有并发宽限路径退化为 30012。

### 签发（登录 / 注册 / 改密码换新）

1. 生成随机串，算 SHA-256。
2. 登录和注册新建 `family_id`；改密码时旧的链全部作废后再新建一条。
3. 插一行：`expires_at = now + 7 天`，`family_expires_at = now + 30 天`。
4. 控制器把原串写进 Cookie，响应体只返回 access token，**不返回 refresh 原串**。
5. 登录成功后顺手清理该用户已经过期/作废的老行，避免表无限长；没有全局定时任务。

### 注销 `POST /api/auth/logout`

现在的实现要求 access token 有效，过期后就注销不了，而 refresh Cookie 还活着，会出现“退出七天内又回来”的坑。改成：

- `/auth/logout` 进白名单，不再经过 `JwtAuthFilter`。
- 控制器自己解析 `Authorization`：**签名验证通过且未过期**才把 jti 拉黑；已过期忽略（本来也过不了过滤器）；签名错误或格式错误一律忽略。绝不只解 payload 就信 jti。
- 按 Cookie 作废整条 refresh family、删宽限缓存、清 Cookie，永远返回成功。

### 改密码 `PUT /api/auth/password`

1. 现有校验（旧密码、新旧不同）不变。
2. `token_version + 1` 后先 `revokeAllByUserId`，其他设备的 refresh 全部失效。
3. 给当前设备新开一条 family，发新 Cookie，同时返回新 access token，当前设备无缝继续。

### 注销账号 `DELETE /api/auth/account`

删任务、删账号、`deleteByUserId` 删 refresh 记录放在同一个数据库事务里；宽限缓存的删除是尽力而为，失败也不影响（key 自己 10 秒过期）。控制器最后清 Cookie。

## 四、Cookie 与配置

Cookie 名 `taskflow-refresh`，属性：

- `HttpOnly`
- `SameSite=Strict`
- `Path=/api/auth`（只在认证接口上出现，不跟任务接口跑）
- `Max-Age=604800`（7 天，每次刷新重设）
- `Secure` 由 `jwt.refresh.cookie-secure` 控制，本地 HTTP 默认 `false`；为 `false` 时启动打一条 WARN，提醒只适合本地。生产必须设 `COOKIE_SECURE=true`，文档写死。

不用 `__Host-` 前缀：它要求 `Path=/` 且不带 Domain，会和这里“Cookie 只发给 `/api/auth`”的收敛目标冲突；两者只能选一个，这里选路径收敛。

`JwtProperties` 新增：

```yaml
jwt:
  expiration-minutes: 30          # access token，原来是 120
  refresh:
    expiration-days: 7
    max-lifetime-days: 30         # family 绝对寿命，刷新不延长
    grace-seconds: 10
    cookie-name: taskflow-refresh
    cookie-secure: ${COOKIE_SECURE:false}
```

Cookie 读写集中在 `RefreshTokenCookie` 组件；宽限缓存抽成 `RefreshGraceCache` 接口，生产用 Redis 实现，测试用内存实现，和现有黑名单/限流的做法一致。

## 五、错误码与日志

`Constants.ErrorCode` 新增：

- `REFRESH_TOKEN_INVALID = 30012`：refresh 缺失、查不到、已过期，或宽限缓存取不到。
- `REFRESH_TOKEN_REUSED = 30013`：轮换后超过宽限期再次使用，本条触发重放检测。
- `REFRESH_SESSION_REVOKED = 30014`：整条链已经作废（改密码、注销、禁用、重放连坐、超过绝对寿命）。

语义分开，排障时能区分“有人在重放”和“我自己把会话踢了”。30013 打 WARN；30014 打 INFO。所有记录只带 userId、familyId。

认证相关响应统一加 `Cache-Control: no-store`。

## 六、前端行为

`static/js/api.js`：

1. `getToken()` 不再因为本地 `expiresAt` 过期就清会话；过期交给刷新流程。
2. 新增模块级 `refreshPromise` 做单飞：同一页面多个请求同时需要刷新，只发一次 `/auth/refresh`。
3. **主动刷新**：发请求前如果 `expiresAt - now < 60 秒`，先走单飞刷新再发原请求，避免每 30 分钟的第一个请求串行等一个刷新往返。
4. 401 兜底：不是刷新请求本身、且未重试过时，刷新成功就重放原请求一次；刷新失败才 `clearSession()` 跳登录。
5. `refreshSession()` 成功后 `saveSession()`，写回新 access token 和新的 `expiresAt`。
6. `isLoggedIn()` 仍按“本地有没有 token”判断；没有 token 就不自动刷新，避免退出后残留 Cookie 把页面又拉回工作台。
7. 退出登录调服务端接口，本地会话无论成败都清。

多标签页各有一份单飞 promise；跨标签的并发刷新由后端行锁 + 宽限缓存兜底，两边拿到的是同一张新票。

安全边界写清：HttpOnly 只防“把长期凭证偷走离线用”，同源 XSS 仍然可以直接 `fetch('/api/auth/refresh', {credentials:'include'})` 换一张 access token 在线冒充。现有 `SecurityHeadersFilter` 的 CSP `script-src 'self'` 是另一层，别把 HttpOnly 当万能。

## 七、测试

新增 `AuthRefreshTest`（MockMvc，沿用现有集成测试基础设施）：

1. 登录响应带 `Set-Cookie`，`HttpOnly` / `SameSite=Strict` / `Path=/api/auth` 正确，响应体里没有 refresh 原串。
2. 刷新成功：返回新 access token，Cookie 被替换，新 token 能访问 `/auth/me`。
3. 10 秒内旧 Cookie 再用一次，拿到的**和第一次刷新完全相同的新 refresh 原串**（宽限缓存路径），库里该 family 只有一张新行。
4. 用 JDBC 把旧行 `rotated_at` 改到 11 秒前，再用旧 Cookie → 401 / 30013；随后用该 family 最新的 Cookie 刷新 → 401 / 30014（整链已作废）。
5. 过期票：JDBC 把 `expires_at` 改到过去 → 401 / 30014，整链作废。
6. 绝对寿命：JDBC 把 `family_expires_at` 改到过去 → 401 / 30014。
7. 没有 Cookie → 401 / 30012。
8. 注销：清 Cookie 且 refresh 失效；access token 已过期时注销仍返回成功。
9. 改密码：其他设备（先登录拿第二条链）的 refresh → 30014；当前设备拿到新 Cookie 且能刷新。
10. 禁用用户后刷新 → 401 / 30001，整链作废。
11. 注销账号后 refresh 记录被删。

新增并发用例（单独测试类，不加 `@Transactional`）：两个线程用同一张 refresh 原串同时刷新，断言两边拿到同一张新票、库里该 family 只有一张未轮换的新行。这条直接验证 `FOR UPDATE` 和宽限缓存。

现有 64 条预期不用改断言：查过测试，没有断言 `expiresIn=7200`，唯一一条 logout 用例带有效 Authorization，白名单化后仍走 controller 拉黑。实测若挂，按真实原因改，不为绿改断言。V4 迁移在干净库 `task_manager_verify` 上执行两次，确认可重复执行。

## 八、实现与提交顺序

1. **存储层**：V4 迁移、`RefreshToken` 实体、`RefreshTokenMapper` + XML、`RefreshTokenService`（签发/轮换/作废/哈希/清理）、`RefreshGraceCache` 接口 + Redis 实现 + 内存替身。跑测试。
2. **接口层**：`AuthSession` 内部返回体、`RefreshTokenCookie`、登录/注册种 Cookie、`/auth/refresh`、logout 白名单化并验签、改密码/删号联动、错误码、`Cache-Control: no-store`。跑测试。
3. **前端**：`api.js` 主动刷新 + 单飞 + 401 重放。浏览器实测。
4. **测试与文档**：`AuthRefreshTest`、并发用例、`AGENTS.md` 进度与新配置、`.env.example` 补 `COOKIE_SECURE`。跑全量测试。

每步一个提交，提交信息写“为什么”。

## 九、明确不做

- 不做单会话模式：多设备各自一条 family，互不影响。
- 不做“记住我”延长 refresh：7 天滑动，但不超过 30 天绝对寿命。
- 不引入 CSRF token：同源部署 + `SameSite=Strict` 足够，项目没有跨域客户端。
- 不把 refresh 状态迁到 Redis：Redis 只暂存 10 秒宽限原串，会话状态仍在 MySQL。
- 不做 refresh 接口限流：刷新需要有效随机串，猜中的成本远高于登录撞库；后面要加也挂在现有 `LoginAttemptService` 旁边。
- 不做全局定时清理：登录/刷新时顺手清该用户的老行；这个体量够用，等真有量再上定时任务。
