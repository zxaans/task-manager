# refresh token 设计（2026-11-07，二轮评审修订版）

> 状态：按第二轮评审修订，待作者确认后进入实现。
> 目标：access token 从 2 小时缩到 30 分钟，用 HttpOnly Cookie 里的 refresh token 续期；refresh 每次轮换，带重放检测、5 秒并发宽限和 30 天家族绝对寿命。

## 一、总体形状

- access token 仍是 JWT（HS256，`jti` / `username` / `ver`），有效期 30 分钟，放 `Authorization: Bearer`，前端存 localStorage。
- refresh token 是不透明随机串：32 字节 `SecureRandom`，Base64URL 编码，43 个字符。前端只拿到原串，存 HttpOnly Cookie；数据库只存 SHA-256 十六进制值。
- 会话链用 `family_id` 表示：每次登录/注册开一条新链，每次刷新在同一链里换新票；判到重放就把整条链作废。
- refresh 有效期 7 天，滑动续期；整条 family 另有 30 天绝对寿命，从登录那一刻算，刷新不延长。
- 轮换宽限 5 秒（二轮评审建议从 10 秒收紧；多标签竞态是毫秒级，5 秒已经够宽）。宽限期内旧票再次使用时，**返回已经签发的那张新票**，不签发分支票。
- refresh 状态存 MySQL。Redis 只承担两件事：access token 的 jti 黑名单、登录限流；外加一个 5 秒的宽限交接缓存。**这里必须说清：交接缓存里放的是一张可直接使用的 refresh 原串，Redis 的安全角色因此变重了**，能读 Redis 的人在 5 秒窗口内可以劫持会话。TTL 极短、按 family 单键、登出即删，接受这个暴露；生产 Redis 至少要有密码、只绑内网或 localhost。
- 时间统一用 Java 侧 `LocalDateTime.now()`，所有 SQL 时间参数都由 Java 传入，不使用 SQL `NOW()`。字段用 `DATETIME(3)`。多实例时钟漂移不在本期范围，假设单实例 + NTP。

## 二、数据模型

新迁移 `src/main/resources/db/migration/V4__create_refresh_token.sql`，可重复执行（`CREATE TABLE IF NOT EXISTS`）。

表 `refresh_token`：

| 列 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT PK AUTO_INCREMENT | 主键 |
| `user_id` | BIGINT NOT NULL | 所属用户，索引 `idx_user_id` |
| `token_hash` | CHAR(64) NOT NULL | SHA-256 十六进制，唯一索引 `uk_token_hash` |
| `family_id` | CHAR(36) NOT NULL | 会话链 UUID，索引 `idx_family_id` |
| `created_at` | DATETIME(3) NOT NULL | 签发时间，Java 传入 |
| `expires_at` | DATETIME(3) NOT NULL | 滑动过期时间，索引 `idx_expires_at` |
| `family_expires_at` | DATETIME(3) NOT NULL | 家族绝对过期时间，登录时 +30 天，轮换只复制 |
| `rotated_at` | DATETIME(3) NULL | 被轮换掉的时刻；非空表示已经换过新票 |
| `revoked_at` | DATETIME(3) NULL | 作废时刻；非空表示整张票不可用 |

不建外键：和 `task.user_id` 保持一致，删用户时由应用层同事务清理。

实体 `RefreshToken`，Mapper `RefreshTokenMapper`（MyBatis-Plus `BaseMapper` + XML）：

- `selectByHashForUpdate(String tokenHash)`：`SELECT ... FOR UPDATE`，刷新事务第一条语句。
- `markRotated(Long id, LocalDateTime rotatedAt)`：`UPDATE ... SET rotated_at = ? WHERE id = ? AND rotated_at IS NULL`，返回影响行数。
- `revokeFamily(String familyId, LocalDateTime revokedAt)`。
- `revokeAllByUserId(Long userId, LocalDateTime revokedAt)`。
- `deleteByUserId(Long userId)`。
- `deleteStaleByUserId(Long userId, LocalDateTime now, LocalDateTime revokedBefore)`：条件是 `expires_at < now OR family_expires_at < now OR revoked_at < revokedBefore`。

## 三、并发与轮换

MySQL 5.7 默认 REPEATABLE READ（本机实测），普通 `SELECT` 是快照读，两个并发事务都会看到 `rotated_at IS NULL`，光靠事务不互斥。用双保险：

1. 刷新事务第一条语句 `selectByHashForUpdate`，按唯一索引锁住这一行；同一张票的第二个请求阻塞到第一个提交。
2. 轮换仍执行 `markRotated(id, now)` 条件更新并检查影响行数；为 0 转宽限/重放分支。

### 刷新 `POST /api/auth/refresh`

白名单接口，不要求 access token。读 Cookie：

1. 没有 Cookie → 401 / 30012，清 Cookie。
2. `selectByHashForUpdate` 查不到 → 401 / 30012，清 Cookie。
3. 用户不存在或被禁用 → 作废整条 family，401 / 30001，清 Cookie。
4. 该行 `expires_at < now` → 401 / 30012，清 Cookie，**不作废 family**。单张票过期不是失窃信号；作废会白送一个把活跃会话踢下线的 DoS。
5. `family_expires_at < now` → 作废整条 family，401 / 30014，清 Cookie。
6. `revoked_at` 非空 → 401 / 30014，清 Cookie。
7. `rotated_at` 为空：条件更新旧行（影响行数必须为 1），同 family 插新行（`expires_at = now + 7 天`，`family_expires_at` 照抄），**在事务提交前**把新原串写进 Redis 宽限缓存（key 用 `family_id`，TTL = 5 秒），返回新 Cookie。
8. `rotated_at` 距 `now` ≤ 5 秒：从宽限缓存取该 family 当前最新原串；取到就直接返回同一张票，不再插行；取不到（Redis 挂了或 key 已淘汰）→ 401 / 30012，清 Cookie，但不作废 family。
9. `rotated_at` 距 `now` > 5 秒：作废整条 family，401 / 30013，清 Cookie，打 WARN 日志（userId、familyId，不记原串和哈希）。

**缓存写入时机的硬规定**：必须在事务提交之前完成，也就是在 `FOR UPDATE` 行锁释放之前。如果放到提交之后，第二个并发请求拿到锁、看到宽限、去读缓存时可能正好 miss，合法标签页被登出。Redis 往返进了持锁临界区，换正确性，值得。Redis 写失败选可用性：照常提交，宽限路径退化为 30012；若数据库提交随后失败，在 catch 里删掉缓存 key，避免留下指向不存在行的票。

**异常与事务的硬规定**：重放、禁用、家族到期三条路径都是"先 `revokeFamily` 再抛异常"。`RefreshTokenException` 是 `RuntimeException`，默认会回滚整个事务，刚作的废等于白作，攻击者还能继续用那张票。`RefreshTokenServiceImpl.rotate` 和 `AuthServiceImpl.refresh` 两处事务边界都必须标 `@Transactional(noRollbackFor = RefreshTokenException.class)`；实现时必须有一条测试盯着这个语义（重放后同链再刷新要回 30014）。

宽限缓存是 5 秒的交接缓冲，不是会话存储。登出、改密、家族作废时顺手删 key（尽力而为，失败也会自然过期）。

### 签发（登录 / 注册 / 改密码换新）

1. 生成随机串，算 SHA-256。
2. 登录和注册新建 `family_id`；改密码时旧的链全部作废后再新建一条。
3. 插一行：`expires_at = now + 7 天`，`family_expires_at = now + 30 天`。
4. 控制器把原串写进 Cookie，响应体只返回 access token，**不返回 refresh 原串**。
5. **只在登录成功后清理**该用户的老行（条件见 `deleteStaleByUserId`）。不放在刷新事务里：那边持着 `FOR UPDATE` 行锁，DELETE 只会拉长临界区、增加死锁面。

### 注销 `POST /api/auth/logout`

现在的实现要求 access token 有效，过期后就注销不了，而 refresh Cookie 还活着，会出现“退出七天内又回来”的坑。改成：

- `/auth/logout` 进白名单，不再经过 `JwtAuthFilter`。
- 控制器自己解析 `Authorization`：**签名验证通过且未过期**才把 jti 拉黑；已过期忽略；签名错误或格式错误一律忽略。绝不只解 payload 就信 jti。
- 按 Cookie 作废整条 family、删宽限缓存、清 Cookie，永远返回成功。

### 改密码 `PUT /api/auth/password`

1. 现有校验（旧密码、新旧不同）不变。
2. `token_version + 1` 后先 `revokeAllByUserId`，其他设备的 refresh 全部失效。
3. 给当前设备新开一条 family，发新 Cookie，同时返回新 access token，当前设备无缝继续。

### 注销账号 `DELETE /api/auth/account`

删任务、删账号、`deleteByUserId` 删 refresh 记录放在同一个数据库事务里；宽限缓存删除尽力而为（失败也会 5 秒后过期）。控制器最后清 Cookie。

## 四、白名单匹配机制

现有 `JwtAuthFilter.isWhitelisted` 用的是 `AntPathMatcher.match(pattern, path)`，逐条精确模式匹配，**不是前缀匹配**。`application.yml` 里加两条：

- `/auth/refresh`
- `/auth/logout`

只会放行这两个路径，`/auth/me`、`/auth/password`、`/auth/account` 仍然要 access token。加一条测试钉死：无 token 请求 `/auth/me` 仍是 401/30001，请求 `/auth/refresh` 到达控制器并返回 30012，而不是未授权。以后谁把匹配改成 `startsWith("/auth")`，这条测试会红。

## 五、Cookie 与配置

Cookie 基础名 `taskflow-refresh`；当 `cookie-secure=true` 时实际名字加 `__Secure-` 前缀（`__Secure-taskflow-refresh`），本地 HTTP 仍用普通名。`__Secure-` 只要求 `Secure`，不限制 `Path`，所以能和路径收敛共存；`__Host-` 要求 `Path=/`，和这里冲突，不采用。

- `HttpOnly`
- `SameSite=Strict`
- `Path=/api/auth`
- `Max-Age=604800`（7 天，每次刷新重设）
- `Secure` 由 `jwt.refresh.cookie-secure` 控制，本地默认 `false`；为 `false` 时启动打 WARN。另加一条启动校验：`spring.profiles.active` 含 `prod` 且 `cookie-secure=false` 时直接启动失败——本地没有 prod profile，不会被误杀，生产误配也不会带病跑。

`JwtProperties` 新增：

```yaml
jwt:
  expiration-minutes: 30          # access token，原来是 120
  refresh:
    expiration-days: 7
    max-lifetime-days: 30         # family 绝对寿命，刷新不延长
    grace-seconds: 5
    cookie-name: taskflow-refresh
    cookie-secure: ${COOKIE_SECURE:false}
```

Cookie 读写集中在 `RefreshTokenCookie` 组件；宽限缓存抽成 `RefreshGraceCache` 接口，生产 Redis 实现，测试内存实现，和现有黑名单/限流的做法一致。

## 六、错误码与日志

`Constants.ErrorCode` 新增：

- `REFRESH_TOKEN_INVALID = 30012`：refresh 缺失、查不到、单张票 `expires_at` 已过，或宽限缓存取不到。
- `REFRESH_TOKEN_REUSED = 30013`：轮换超过宽限期再次使用，本条触发重放检测。
- `REFRESH_SESSION_REVOKED = 30014`：整条链已经作废（改密码、注销、禁用、重放连坐、超过家族绝对寿命）。

单张票过期只回 30012、不作废家族；家族绝对寿命到期才回 30014 并作废。语义分开，排障能区分“死票”和“链没了”。30013 打 WARN；30014 打 INFO；只带 userId、familyId。

已知取舍：作废超过 7 天的行会被懒清理删掉，之后再拿来用会从 30014 变成 30012。客户端处理一样，纯排障噪音，接受。

认证相关响应统一加 `Cache-Control: no-store`。

## 七、前端行为

`static/js/api.js`：

1. `getToken()` 不再因为本地 `expiresAt` 过期就清会话；过期交给刷新流程。
2. 模块级 `refreshPromise` 做单飞：同一页面多个请求同时需要刷新，只发一次 `/auth/refresh`。
3. **主动刷新**：发请求前如果 `expiresAt - now < 60 秒`，先走单飞刷新再发原请求，避免每 30 分钟第一个请求串行等一个刷新往返。
4. 401 兜底：不是刷新请求本身、且未重试过时，刷新成功就重放原请求一次；刷新失败才 `clearSession()` 跳登录。
5. `refreshSession()` 成功后 `saveSession()`，写回新 access token 和新的 `expiresAt`。
6. `isLoggedIn()` 仍按“本地有没有 token”判断；没有 token 就不自动刷新。
7. 退出登录调服务端接口，本地会话无论成败都清。

安全边界：HttpOnly 只防“把长期凭证偷走离线用”，同源 XSS 仍可直接 `fetch('/api/auth/refresh', {credentials:'include'})` 换 access token 在线冒充。同票宽限还有一个固有代价：**旧票失窃者只要在轮换后 5 秒内用一次，就能拿到当前活票，之后与受害者同权，30013 不会触发**；宽限命中和另一个标签页在服务端无法区分。这个风险被 XSS 边界支配，定级为“披露并接受”，不做命中计数（窃贼只需命中一次，计数抓不住）。

## 八、测试

新增 `AuthRefreshTest`（MockMvc，沿用现有集成测试基础设施）：

1. 登录响应带 `Set-Cookie`，`HttpOnly` / `SameSite=Strict` / `Path=/api/auth` 正确，响应体里没有 refresh 原串。
2. 刷新成功：返回新 access token，Cookie 被替换，新 token 能访问 `/auth/me`。
3. 5 秒内旧 Cookie 再用一次，拿到的**和第一次刷新完全相同的新 refresh 原串**（宽限缓存路径），库里该 family 只有一张新行。
4. 用 JDBC 把旧行 `rotated_at` 改到 6 秒前，再用旧 Cookie → 401 / 30013；随后用该 family 最新的 Cookie 刷新 → 401 / 30014。
5. 单张票过期：JDBC 把某张旧票 `expires_at` 改到过去，用它刷新 → 401 / 30012；**同 family 的当前票仍然能刷新成功**，证明没有连坐。
6. 家族绝对寿命：JDBC 把 `family_expires_at` 改到过去 → 401 / 30014，整链作废。
7. 没有 Cookie → 401 / 30012。
8. 注销：清 Cookie 且 refresh 失效（30014）；access token 已过期时注销仍返回成功。
9. 改密码：其他设备（先登录拿第二条链）的 refresh → 30014；当前设备拿到新 Cookie 且能刷新。
10. 禁用用户后刷新 → 401 / 30001，整链作废。
11. 注销账号后 refresh 记录被删。
12. 白名单精确性：无 token 请求 `/auth/me` → 401/30001；`/auth/refresh` 无 Cookie → 30012，说明请求进到了控制器。

新增并发用例（单独测试类，不加 `@Transactional`）：两个线程用同一张 refresh 原串同时刷新，断言两边拿到同一张新票、库里该 family 只有一张未轮换的新行。这条同时验证 `FOR UPDATE` 和“缓存先于提交写入”。

现有 64 条预期不用改断言：没有 `expiresIn=7200` 断言，唯一 logout 用例带有效 Authorization，白名单化后仍走控制器拉黑。实测若挂，按真实原因改，不为绿改断言。V4 迁移在干净库 `task_manager_verify` 上执行两次，确认可重复执行。

## 九、实现与提交顺序

1. **存储层**：V4 迁移、`RefreshToken` 实体、`RefreshTokenMapper` + XML、`RefreshTokenService`（签发/轮换/作废/哈希/清理）、`RefreshGraceCache` 接口 + Redis 实现 + 内存替身。跑测试。
2. **接口层**：`AuthSession` 内部返回体、`RefreshTokenCookie`、登录/注册种 Cookie、`/auth/refresh`、logout 白名单化并验签、改密码/删号联动、错误码、`Cache-Control: no-store`。跑测试。
3. **前端**：`api.js` 主动刷新 + 单飞 + 401 重放。浏览器实测。
4. **测试与文档**：`AuthRefreshTest`、并发用例、`AGENTS.md` 进度与新配置、`.env.example` 补 `COOKIE_SECURE`。跑全量测试。

每步一个提交，提交信息写“为什么”。

## 十、明确不做

- 不做单会话模式：多设备各自一条 family，互不影响。
- 不做“记住我”延长 refresh：7 天滑动，但不超过 30 天绝对寿命。
- 不引入 CSRF token：同源部署 + `SameSite=Strict` 足够，项目没有跨域客户端。
- refresh 状态不迁到 Redis：Redis 只暂存 5 秒宽限原串，会话仍在 MySQL。
- 不做 refresh 接口限流：刷新需要有效随机串，猜中成本远高于登录撞库。
- 不做全局定时清理：只在登录成功后清该用户的老行；**休眠用户的行会留到手动清理，这是已接受的取舍，不是“够用”**。真上量再补定时任务。
