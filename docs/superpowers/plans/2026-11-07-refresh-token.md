# refresh token 轮换 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 给 task-manager 加 refresh token：access token 缩到 30 分钟，refresh 放 HttpOnly Cookie，轮换 + 重放检测 + 5 秒并发宽限 + 30 天家族绝对寿命。

**Architecture:** refresh token 是不透明随机串，MySQL 存哈希和会话链；刷新事务用 `SELECT ... FOR UPDATE` 锁行，轮换时在提交前把新原串写进 Redis 的 5 秒宽限缓存，宽限期内的重复请求拿回同一张新票。前端主动提前刷新，401 只做兜底。

**Tech Stack:** Java 17、Spring Boot 3.5.16、MyBatis-Plus 3.5.18、MySQL 5.7、Redis（StringRedisTemplate）、JUnit 5 + MockMvc。

---

## 前置检查

- [ ] **确认基线是绿的**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B test
```
Expected: BUILD SUCCESS，64 个测试全过。如果基线不绿，先停下修基线，不要在这个状态下加新功能。

- [ ] **确认本机 MySQL 和迁移版本**

Run:
```powershell
& "C:\Program Files\MySQL\MySQL Server 5.7\bin\mysql.exe" -uroot -p -D task_manager -e "SHOW COLUMNS FROM sys_user; SHOW COLUMNS FROM task;"
```
Expected: `sys_user` 有 `token_version`，`task` 有 `user_id`。没有就先跑 V1-V3。

---

## Task 1: V4 迁移、实体和哈希工具

**Files:**
- Create: `src/main/resources/db/migration/V4__create_refresh_token.sql`
- Create: `src/main/java/com/example/taskmanager/entity/RefreshToken.java`
- Create: `src/main/java/com/example/taskmanager/util/TokenHashUtil.java`
- Create: `src/test/java/com/example/taskmanager/util/TokenHashUtilTest.java`

- [ ] **Step 1: 先写哈希工具的失败测试**

`src/test/java/com/example/taskmanager/util/TokenHashUtilTest.java`：

```java
package com.example.taskmanager.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class TokenHashUtilTest {

    @Test
    void sha256HexShouldMatchKnownVector() {
        // "abc" 的 SHA-256，用来钉死实现没有走错编码或换行
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                TokenHashUtil.sha256Hex("abc"));
    }

    @Test
    void sameTokenShouldProduceSameHashAndDifferentTokensDifferentHashes() {
        String a = TokenHashUtil.sha256Hex("token-a");
        String b = TokenHashUtil.sha256Hex("token-a");
        String c = TokenHashUtil.sha256Hex("token-b");

        assertEquals(a, b);
        assertNotEquals(a, c);
        assertEquals(64, a.length());
    }
}
```

- [ ] **Step 2: 跑测试，确认失败**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -Dtest=TokenHashUtilTest test
```
Expected: 编译失败，`TokenHashUtil` 不存在。

- [ ] **Step 3: 实现哈希工具**

`src/main/java/com/example/taskmanager/util/TokenHashUtil.java`：

```java
package com.example.taskmanager.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * refresh token 哈希
 *
 * 库里只存 SHA-256，不存原串：拿到库也还原不出一张能用的凭证。
 * refresh token 本身是 256 位随机数，不需要 BCrypt 那种慢哈希；
 * 慢哈希是给低熵密码用的，这里用普通的 SHA-256 足够。
 */
public final class TokenHashUtil {

    private TokenHashUtil() {
    }

    public static String sha256Hex(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // 每个标准 JVM 都有 SHA-256，真没有说明运行环境坏了
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }
}
```

- [ ] **Step 4: 跑测试，确认通过**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -Dtest=TokenHashUtilTest test
```
Expected: BUILD SUCCESS，2 个测试通过。

- [ ] **Step 5: 写 V4 迁移**

`src/main/resources/db/migration/V4__create_refresh_token.sql`：

```sql
-- V4: refresh token 会话链
-- 设计：每次登录开一条 family；每次刷新在同一个 family 里插新行、把旧行 rotated_at 打上。
-- 单张票过期只拒绝这一张，不作废家族；家族绝对寿命到期才整链作废。
-- 可重复执行：CREATE TABLE IF NOT EXISTS。

CREATE TABLE IF NOT EXISTS `refresh_token` (
    `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`           BIGINT       NOT NULL COMMENT '所属用户',
    `token_hash`        CHAR(64)     NOT NULL COMMENT 'refresh token 的 SHA-256 十六进制',
    `family_id`         CHAR(36)     NOT NULL COMMENT '会话链 UUID',
    `created_at`        DATETIME(3)  NOT NULL COMMENT '签发时间，Java 传入',
    `expires_at`        DATETIME(3)  NOT NULL COMMENT '滑动过期时间',
    `family_expires_at` DATETIME(3)  NOT NULL COMMENT '家族绝对过期时间，轮换只复制',
    `rotated_at`        DATETIME(3)  NULL COMMENT '被轮换掉的时刻',
    `revoked_at`        DATETIME(3)  NULL COMMENT '作废时刻',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_token_hash` (`token_hash`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_family_id` (`family_id`),
    KEY `idx_expires_at` (`expires_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COMMENT = 'refresh token 会话链';
```

- [ ] **Step 6: 在干净库上验证迁移可重复执行**

Run:
```powershell
& "C:\Program Files\MySQL\MySQL Server 5.7\bin\mysql.exe" -uroot -p -D task_manager_verify -e "source src\main\resources\db\migration\V4__create_refresh_token.sql"
& "C:\Program Files\MySQL\MySQL Server 5.7\bin\mysql.exe" -uroot -p -D task_manager_verify -e "source src\main\resources\db\migration\V4__create_refresh_token.sql"
& "C:\Program Files\MySQL\MySQL Server 5.7\bin\mysql.exe" -uroot -p -D task_manager_verify -e "SHOW CREATE TABLE refresh_token\G"
```
Expected: 两次都无报错，第二次不会因为表已存在而失败；`SHOW CREATE TABLE` 能看到唯一索引和四个普通索引。`task_manager_verify` 不存在时先建库并执行 `schema.sql` + V1-V3。

- [ ] **Step 7: 写实体**

`src/main/java/com/example/taskmanager/entity/RefreshToken.java`：

```java
package com.example.taskmanager.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * refresh token 会话记录
 *
 * 库里只有哈希，原串只在签发/刷新响应里出现一次。
 * rotated_at 非空表示这张票已经换过新票；revoked_at 非空表示整张票作废。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefreshToken {

    private Long id;
    private Long userId;
    private String tokenHash;
    private String familyId;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    private LocalDateTime familyExpiresAt;
    private LocalDateTime rotatedAt;
    private LocalDateTime revokedAt;
}
```

- [ ] **Step 8: 跑全量测试并提交**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B test
```
Expected: 66 个测试全过（64 + 新增 2）。

```powershell
git add src/main/resources/db/migration/V4__create_refresh_token.sql `
        src/main/java/com/example/taskmanager/entity/RefreshToken.java `
        src/main/java/com/example/taskmanager/util/TokenHashUtil.java `
        src/test/java/com/example/taskmanager/util/TokenHashUtilTest.java
git commit -m "feat: 加 refresh token 表和哈希工具

refresh 原串不能明文落库，先建表和 SHA-256 工具；family_id 用来把一次登录
派生出的所有票串成一条链，后面重放检测靠它整链作废。"
```

---

## Task 2: 宽限缓存接口与 Redis 实现

**Files:**
- Create: `src/main/java/com/example/taskmanager/service/RefreshGraceCache.java`
- Create: `src/main/java/com/example/taskmanager/service/impl/RedisRefreshGraceCache.java`
- Create: `src/test/java/com/example/taskmanager/support/InMemoryRefreshGraceCache.java`
- Create: `src/test/java/com/example/taskmanager/service/RedisRefreshGraceCacheTest.java`
- Modify: `src/test/java/com/example/taskmanager/support/TestTokenBlacklistConfig.java`

- [ ] **Step 1: 写接口**

`src/main/java/com/example/taskmanager/service/RefreshGraceCache.java`：

```java
package com.example.taskmanager.service;

/**
 * refresh 轮换的 5 秒交接缓存
 *
 * 只存“这条 family 当前最新的 refresh 原串”，TTL 由 jwt.refresh.grace-seconds 决定。
 * 它不是会话存储：会话状态在 MySQL，这里只是并发刷新时把同一张新票交回给第二个请求。
 * 生产实现走 Redis；Redis 不可用时 put 尽力而为、get 返回 null，宽限路径退化为 30012。
 */
public interface RefreshGraceCache {

    void put(String familyId, String rawToken);

    String get(String familyId);

    void evict(String familyId);
}
```

- [ ] **Step 2: 写 Redis 实现**

`src/main/java/com/example/taskmanager/service/impl/RedisRefreshGraceCache.java`：

```java
package com.example.taskmanager.service.impl;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.service.RefreshGraceCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * Redis 宽限缓存
 *
 * key 按 family 存，值是一张可用的 refresh 原串，TTL 只有几秒。
 * 这里必须承认安全角色的变化：能读 Redis 的人在窗口内可以劫持会话，
 * 所以生产 Redis 至少要有密码、只绑内网或 localhost。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisRefreshGraceCache implements RefreshGraceCache {

    private static final String KEY_PREFIX = "auth:refresh:grace:";

    private final StringRedisTemplate redisTemplate;
    private final JwtProperties jwtProperties;

    @Override
    public void put(String familyId, String rawToken) {
        try {
            redisTemplate.opsForValue().set(
                    key(familyId), rawToken,
                    jwtProperties.getRefresh().getGraceSeconds(), TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            // 缓存写失败不影响正常轮换，只是并发宽限路径会退化成 30012
            log.warn("refresh 宽限缓存写入失败，familyId={}: {}", familyId, e.getMessage());
        }
    }

    @Override
    public String get(String familyId) {
        try {
            return redisTemplate.opsForValue().get(key(familyId));
        } catch (DataAccessException e) {
            log.warn("refresh 宽限缓存读取失败，familyId={}: {}", familyId, e.getMessage());
            return null;
        }
    }

    @Override
    public void evict(String familyId) {
        try {
            redisTemplate.delete(key(familyId));
        } catch (DataAccessException e) {
            log.warn("refresh 宽限缓存删除失败，familyId={}: {}", familyId, e.getMessage());
        }
    }

    private String key(String familyId) {
        return KEY_PREFIX + familyId;
    }
}
```

- [ ] **Step 3: 写 Redis 实现单元测试**

`src/test/java/com/example/taskmanager/service/RedisRefreshGraceCacheTest.java`：

```java
package com.example.taskmanager.service;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.service.impl.RedisRefreshGraceCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisRefreshGraceCacheTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private RedisRefreshGraceCache cache;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        JwtProperties properties = new JwtProperties();
        properties.getRefresh().setGraceSeconds(5);
        cache = new RedisRefreshGraceCache(redisTemplate, properties);
    }

    @Test
    void putShouldWriteWithConfiguredTtl() {
        cache.put("family-1", "raw-token");

        verify(valueOperations).set("auth:refresh:grace:family-1", "raw-token", 5, TimeUnit.SECONDS);
    }

    @Test
    void getShouldReadByFamilyKey() {
        when(valueOperations.get("auth:refresh:grace:family-1")).thenReturn("raw-token");

        assertEquals("raw-token", cache.get("family-1"));
    }

    @Test
    void getShouldReturnNullWhenRedisFails() {
        when(valueOperations.get("auth:refresh:grace:family-1"))
                .thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("down"));

        assertNull(cache.get("family-1"));
    }
}
```

- [ ] **Step 4: 写测试用内存实现并挂到测试配置**

`src/test/java/com/example/taskmanager/support/InMemoryRefreshGraceCache.java`：

```java
package com.example.taskmanager.support;

import com.example.taskmanager.service.RefreshGraceCache;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 测试用宽限缓存
 *
 * 用过期时间戳模拟 TTL，不启动调度线程；和 InMemoryTokenBlacklistService 一个思路。
 */
public class InMemoryRefreshGraceCache implements RefreshGraceCache {

    private record Entry(String value, long expireAt) {
    }

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final long ttlMillis;

    public InMemoryRefreshGraceCache(long graceSeconds) {
        this.ttlMillis = graceSeconds * 1000;
    }

    @Override
    public void put(String familyId, String rawToken) {
        cache.put(familyId, new Entry(rawToken, System.currentTimeMillis() + ttlMillis));
    }

    @Override
    public String get(String familyId) {
        Entry entry = cache.get(familyId);
        if (entry == null) {
            return null;
        }
        if (entry.expireAt() <= System.currentTimeMillis()) {
            cache.remove(familyId);
            return null;
        }
        return entry.value();
    }

    @Override
    public void evict(String familyId) {
        cache.remove(familyId);
    }
}
```

Modify `src/test/java/com/example/taskmanager/support/TestTokenBlacklistConfig.java`：加 import 和 bean：

```java
import com.example.taskmanager.service.RefreshGraceCache;

    @Bean
    @Primary
    public RefreshGraceCache inMemoryRefreshGraceCache(
            @Value("${jwt.refresh.grace-seconds:5}") long graceSeconds) {
        return new InMemoryRefreshGraceCache(graceSeconds);
    }
```

- [ ] **Step 5: 跑测试**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -Dtest=RedisRefreshGraceCacheTest test
```
Expected: BUILD SUCCESS，3 个测试通过。

- [ ] **Step 6: 提交**

```powershell
git add src/main/java/com/example/taskmanager/service/RefreshGraceCache.java `
        src/main/java/com/example/taskmanager/service/impl/RedisRefreshGraceCache.java `
        src/test/java/com/example/taskmanager/service/RedisRefreshGraceCacheTest.java `
        src/test/java/com/example/taskmanager/support/InMemoryRefreshGraceCache.java `
        src/test/java/com/example/taskmanager/support/TestTokenBlacklistConfig.java
git commit -m "feat: 加 refresh 宽限缓存

并发标签页同时刷新时，第二张旧票要在 5 秒内拿回同一张新票，不能分叉。
缓存只放几秒，Redis 不可用时 get 返回 null，让调用方退化成 30012，不误杀整条链。"
```

---

## Task 3: RefreshTokenMapper 与 RefreshTokenService

**Files:**
- Create: `src/main/java/com/example/taskmanager/mapper/RefreshTokenMapper.java`
- Create: `src/main/resources/mapper/RefreshTokenMapper.xml`
- Create: `src/main/java/com/example/taskmanager/exception/RefreshTokenException.java`
- Create: `src/main/java/com/example/taskmanager/service/RefreshTokenService.java`
- Create: `src/main/java/com/example/taskmanager/service/impl/RefreshTokenServiceImpl.java`
- Modify: `src/main/java/com/example/taskmanager/config/JwtProperties.java`
- Test: `src/test/java/com/example/taskmanager/service/RefreshTokenServiceTest.java`

- [ ] **Step 1: 扩展 JwtProperties**

`src/main/java/com/example/taskmanager/config/JwtProperties.java` 改成：

```java
package com.example.taskmanager.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Data
@Component
@ConfigurationProperties(prefix = "jwt")
public class JwtProperties {

    /** HS256 签名密钥，至少 32 字节；来自 .env 或环境变量 JWT_SECRET */
    private String secret;

    /** access token 有效期（分钟） */
    private long expirationMinutes = 30;

    /** 免登录路径，Ant 风格，相对 context-path */
    private List<String> whitelist = new ArrayList<>();

    /** refresh token 相关配置 */
    private Refresh refresh = new Refresh();

    @Data
    public static class Refresh {
        /** 单张票的滑动有效期（天） */
        private long expirationDays = 7;

        /** 家族绝对寿命（天），刷新不延长 */
        private long maxLifetimeDays = 30;

        /** 并发宽限秒数 */
        private long graceSeconds = 5;

        /** Cookie 基础名 */
        private String cookieName = "taskflow-refresh";

        /** 是否加 Secure；本地 HTTP 为 false，生产必须 true */
        private boolean cookieSecure = false;
    }
}
```

- [ ] **Step 2: 写 Mapper 接口**

`src/main/java/com/example/taskmanager/mapper/RefreshTokenMapper.java`：

```java
package com.example.taskmanager.mapper;

import com.example.taskmanager.entity.RefreshToken;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * refresh_token 表访问接口
 *
 * 刷新链路第一条 SQL 必须是 selectByHashForUpdate：
 * MySQL REPEATABLE READ 下普通 SELECT 是快照读，锁不住并发轮换。
 */
public interface RefreshTokenMapper {

    int insert(RefreshToken token);

    RefreshToken selectByHash(@Param("tokenHash") String tokenHash);

    RefreshToken selectByHashForUpdate(@Param("tokenHash") String tokenHash);

    int markRotated(@Param("id") Long id, @Param("rotatedAt") LocalDateTime rotatedAt);

    int revokeFamily(@Param("familyId") String familyId, @Param("revokedAt") LocalDateTime revokedAt);

    int revokeAllByUserId(@Param("userId") Long userId, @Param("revokedAt") LocalDateTime revokedAt);

    int deleteByUserId(@Param("userId") Long userId);

    int deleteStaleByUserId(@Param("userId") Long userId,
                            @Param("now") LocalDateTime now,
                            @Param("revokedBefore") LocalDateTime revokedBefore);
}
```

- [ ] **Step 3: 写 Mapper XML**

`src/main/resources/mapper/RefreshTokenMapper.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN"
        "http://mybatis.org/dtd/mybatis-3-mapper.dtd">

<mapper namespace="com.example.taskmanager.mapper.RefreshTokenMapper">

    <resultMap id="RefreshTokenResultMap" type="com.example.taskmanager.entity.RefreshToken">
        <id column="id" property="id" jdbcType="BIGINT"/>
        <result column="user_id" property="userId" jdbcType="BIGINT"/>
        <result column="token_hash" property="tokenHash" jdbcType="CHAR"/>
        <result column="family_id" property="familyId" jdbcType="CHAR"/>
        <result column="created_at" property="createdAt" jdbcType="TIMESTAMP"/>
        <result column="expires_at" property="expiresAt" jdbcType="TIMESTAMP"/>
        <result column="family_expires_at" property="familyExpiresAt" jdbcType="TIMESTAMP"/>
        <result column="rotated_at" property="rotatedAt" jdbcType="TIMESTAMP"/>
        <result column="revoked_at" property="revokedAt" jdbcType="TIMESTAMP"/>
    </resultMap>

    <insert id="insert" useGeneratedKeys="true" keyProperty="id"
            parameterType="com.example.taskmanager.entity.RefreshToken">
        INSERT INTO refresh_token
            (user_id, token_hash, family_id, created_at, expires_at, family_expires_at)
        VALUES
            (#{userId}, #{tokenHash}, #{familyId}, #{createdAt}, #{expiresAt}, #{familyExpiresAt})
    </insert>

    <select id="selectByHash" resultMap="RefreshTokenResultMap" parameterType="java.lang.String">
        SELECT id, user_id, token_hash, family_id, created_at, expires_at,
               family_expires_at, rotated_at, revoked_at
        FROM refresh_token
        WHERE token_hash = #{tokenHash}
    </select>

    <!-- 刷新事务第一条语句；必须锁住这一行，普通快照读挡不住并发双花 -->
    <select id="selectByHashForUpdate" resultMap="RefreshTokenResultMap" parameterType="java.lang.String">
        SELECT id, user_id, token_hash, family_id, created_at, expires_at,
               family_expires_at, rotated_at, revoked_at
        FROM refresh_token
        WHERE token_hash = #{tokenHash}
        FOR UPDATE
    </select>

    <update id="markRotated">
        UPDATE refresh_token
        SET rotated_at = #{rotatedAt}
        WHERE id = #{id}
          AND rotated_at IS NULL
    </update>

    <update id="revokeFamily">
        UPDATE refresh_token
        SET revoked_at = #{revokedAt}
        WHERE family_id = #{familyId}
          AND revoked_at IS NULL
    </update>

    <update id="revokeAllByUserId">
        UPDATE refresh_token
        SET revoked_at = #{revokedAt}
        WHERE user_id = #{userId}
          AND revoked_at IS NULL
    </update>

    <delete id="deleteByUserId">
        DELETE FROM refresh_token WHERE user_id = #{userId}
    </delete>

    <delete id="deleteStaleByUserId">
        DELETE FROM refresh_token
        WHERE user_id = #{userId}
          AND (
                expires_at &lt; #{now}
                OR family_expires_at &lt; #{now}
                OR (revoked_at IS NOT NULL AND revoked_at &lt; #{revokedBefore})
              )
    </delete>

</mapper>
```

- [ ] **Step 4: 写 refresh 专用异常**

`src/main/java/com/example/taskmanager/exception/RefreshTokenException.java`：

```java
package com.example.taskmanager.exception;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * refresh token 失败
 *
 * 和 BusinessException 分开，是因为 refresh 失败要返回 HTTP 401：
 * 前端拦截器只认 401 才会清会话跳登录；普通业务失败仍是 200 + code。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RefreshTokenException extends RuntimeException {

    private final int errorCode;

    public RefreshTokenException(int errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
```

- [ ] **Step 5: 写 Service 接口**

`src/main/java/com/example/taskmanager/service/RefreshTokenService.java`：

```java
package com.example.taskmanager.service;

import com.example.taskmanager.entity.SysUser;

/**
 * refresh token 的签发、轮换、作废
 *
 * 会话状态全在 MySQL；RefreshGraceCache 只负责 5 秒并发交接。
 */
public interface RefreshTokenService {

    /** 新建一条 family，返回 refresh 原串 */
    String issue(Long userId);

    /** 轮换：旧票换新票，返回用户和新原串 */
    Rotation rotate(String rawToken);

    /** 按原串作废整条 family；找不到就忽略 */
    void revokeByRawToken(String rawToken);

    /** 改密码/禁用：作废该用户所有 family */
    void revokeAllForUser(Long userId);

    /** 注销账号：删除该用户所有 refresh 记录 */
    void deleteAllForUser(Long userId);

    /** 登录成功后清理该用户的过期/老作废行 */
    void cleanupForUser(Long userId);

    record Rotation(SysUser user, String rawToken) {
    }
}
```

- [ ] **Step 6: 写 Service 实现**

`src/main/java/com/example/taskmanager/service/impl/RefreshTokenServiceImpl.java`：

```java
package com.example.taskmanager.service.impl;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.RefreshToken;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.exception.RefreshTokenException;
import com.example.taskmanager.mapper.RefreshTokenMapper;
import com.example.taskmanager.mapper.SysUserMapper;
import com.example.taskmanager.service.RefreshGraceCache;
import com.example.taskmanager.service.RefreshTokenService;
import com.example.taskmanager.util.TokenHashUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;

/**
 * refresh token 实现
 *
 * 轮换的临界区顺序不能变：
 *   1. selectByHashForUpdate 锁行
 *   2. 条件更新旧行 + 插新行
 *   3. 提交前写宽限缓存
 * 缓存放到提交之后，会精确制造“第二个请求拿锁后读不到缓存”的窗口。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenMapper refreshTokenMapper;
    private final SysUserMapper sysUserMapper;
    private final RefreshGraceCache refreshGraceCache;
    private final JwtProperties jwtProperties;

    @Override
    @Transactional
    public String issue(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        String rawToken = newRawToken();

        refreshTokenMapper.insert(RefreshToken.builder()
                .userId(userId)
                .tokenHash(TokenHashUtil.sha256Hex(rawToken))
                .familyId(UUID.randomUUID().toString())
                .createdAt(now)
                .expiresAt(now.plusDays(jwtProperties.getRefresh().getExpirationDays()))
                .familyExpiresAt(now.plusDays(jwtProperties.getRefresh().getMaxLifetimeDays()))
                .build());

        return rawToken;
    }

    @Override
    // noRollbackFor 不是可选优化：重放/禁用/家族到期三条路径都是"先 revokeFamily 再抛异常"，
    // 默认遇 RuntimeException 回滚会把刚作的废一起撤掉，攻击者还能接着用那张票。
    @Transactional(noRollbackFor = RefreshTokenException.class)
    public Rotation rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw invalid();
        }

        LocalDateTime now = LocalDateTime.now();
        String tokenHash = TokenHashUtil.sha256Hex(rawToken);
        RefreshToken token = refreshTokenMapper.selectByHashForUpdate(tokenHash);

        if (token == null) {
            throw invalid();
        }

        SysUser user = sysUserMapper.selectById(token.getUserId());
        if (user == null || !Integer.valueOf(Constants.UserStatus.ENABLED).equals(user.getStatus())) {
            refreshTokenMapper.revokeFamily(token.getFamilyId(), now);
            refreshGraceCache.evict(token.getFamilyId());
            log.info("refresh 失败，用户不存在或已禁用: userId={}", token.getUserId());
            throw new RefreshTokenException(Constants.ErrorCode.UNAUTHORIZED, "账号不存在或已被禁用");
        }

        // 单张票过期不是失窃信号：只拒绝这一张，不作废家族，避免拿死票把活跃会话踢下线
        if (token.getExpiresAt().isBefore(now)) {
            throw invalid();
        }

        // 家族绝对寿命到期才整链作废
        if (token.getFamilyExpiresAt().isBefore(now)) {
            refreshTokenMapper.revokeFamily(token.getFamilyId(), now);
            refreshGraceCache.evict(token.getFamilyId());
            log.info("refresh 失败，家族已到绝对寿命: userId={}, familyId={}",
                    user.getId(), token.getFamilyId());
            throw revoked();
        }

        if (token.getRevokedAt() != null) {
            log.info("refresh 失败，链已作废: userId={}, familyId={}", user.getId(), token.getFamilyId());
            throw revoked();
        }

        if (token.getRotatedAt() != null) {
            return handleRotated(token, user, now);
        }

        int rows = refreshTokenMapper.markRotated(token.getId(), now);
        if (rows != 1) {
            // 正常有 FOR UPDATE 不会走到这里；真走到说明锁策略被破坏了，按已轮换处理
            RefreshToken current = refreshTokenMapper.selectByHashForUpdate(tokenHash);
            if (current == null) {
                throw invalid();
            }
            return handleRotated(current, user, now);
        }

        String newRawToken = newRawToken();
        RefreshToken next = RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(TokenHashUtil.sha256Hex(newRawToken))
                .familyId(token.getFamilyId())
                .createdAt(now)
                .expiresAt(now.plusDays(jwtProperties.getRefresh().getExpirationDays()))
                .familyExpiresAt(token.getFamilyExpiresAt())
                .build();
        refreshTokenMapper.insert(next);

        // 必须在事务提交前写缓存；注册回滚钩子，数据库提交失败时把缓存清掉
        refreshGraceCache.put(token.getFamilyId(), newRawToken);
        evictGraceOnRollback(token.getFamilyId());

        return new Rotation(user, newRawToken);
    }

    private Rotation handleRotated(RefreshToken token, SysUser user, LocalDateTime now) {
        long seconds = Duration.between(token.getRotatedAt(), now).getSeconds();
        long graceSeconds = jwtProperties.getRefresh().getGraceSeconds();

        if (seconds <= graceSeconds) {
            String cached = refreshGraceCache.get(token.getFamilyId());
            if (cached == null) {
                // 缓存没命中：不清链，避免误伤其他标签页；让这个请求重新登录
                log.warn("refresh 宽限缓存未命中: userId={}, familyId={}", user.getId(), token.getFamilyId());
                throw invalid();
            }
            return new Rotation(user, cached);
        }

        refreshTokenMapper.revokeFamily(token.getFamilyId(), now);
        refreshGraceCache.evict(token.getFamilyId());
        log.warn("refresh 重放检测命中，整链作废: userId={}, familyId={}", user.getId(), token.getFamilyId());
        throw new RefreshTokenException(Constants.ErrorCode.REFRESH_TOKEN_REUSED,
                "登录状态异常，请重新登录");
    }

    @Override
    @Transactional
    public void revokeByRawToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        RefreshToken token = refreshTokenMapper.selectByHash(TokenHashUtil.sha256Hex(rawToken));
        if (token == null) {
            return;
        }
        refreshTokenMapper.revokeFamily(token.getFamilyId(), LocalDateTime.now());
        refreshGraceCache.evict(token.getFamilyId());
    }

    @Override
    @Transactional
    public void revokeAllForUser(Long userId) {
        refreshTokenMapper.revokeAllByUserId(userId, LocalDateTime.now());
    }

    @Override
    @Transactional
    public void deleteAllForUser(Long userId) {
        refreshTokenMapper.deleteByUserId(userId);
    }

    @Override
    @Transactional
    public void cleanupForUser(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        refreshTokenMapper.deleteStaleByUserId(userId, now, now.minusDays(7));
    }

    private void evictGraceOnRollback(String familyId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    refreshGraceCache.evict(familyId);
                }
            }
        });
    }

    private RefreshTokenException invalid() {
        return new RefreshTokenException(Constants.ErrorCode.REFRESH_TOKEN_INVALID,
                "登录状态已失效，请重新登录");
    }

    private RefreshTokenException revoked() {
        return new RefreshTokenException(Constants.ErrorCode.REFRESH_SESSION_REVOKED,
                "登录状态已失效，请重新登录");
    }

    private String newRawToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
```

- [ ] **Step 7: 加错误码**

`src/main/java/com/example/taskmanager/constant/Constants.java` 的 `ErrorCode` 里，在 `LOGIN_RATE_LIMITED` 后面加：

```java
        public static final int REFRESH_TOKEN_INVALID = 30012;    // refresh 缺失/查不到/单张票过期/宽限缓存未命中
        public static final int REFRESH_TOKEN_REUSED = 30013;     // 轮换后超过宽限期再次使用，整链作废
        public static final int REFRESH_SESSION_REVOKED = 30014;  // 整条链已作废（改密/注销/禁用/家族到期）
```

- [ ] **Step 8: 跑编译**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -DskipTests compile
```
Expected: BUILD SUCCESS。此时 `AuthService` 还没改，编译应该仍然通过（新类没被旧代码引用）。

- [ ] **Step 9: 提交**

```powershell
git add src/main/java/com/example/taskmanager/config/JwtProperties.java `
        src/main/java/com/example/taskmanager/constant/Constants.java `
        src/main/java/com/example/taskmanager/exception/RefreshTokenException.java `
        src/main/java/com/example/taskmanager/mapper/RefreshTokenMapper.java `
        src/main/resources/mapper/RefreshTokenMapper.xml `
        src/main/java/com/example/taskmanager/service/RefreshTokenService.java `
        src/main/java/com/example/taskmanager/service/impl/RefreshTokenServiceImpl.java
git commit -m "feat: 实现 refresh token 轮换与重放检测

普通 SELECT 在 REPEATABLE READ 下是快照读，锁不住并发；轮换必须从
SELECT ... FOR UPDATE 开始，条件更新再兜一层。宽限缓存放在提交前写，
否则第二个请求拿锁后会读到空缓存。单张票过期只回 30012，不作废家族。"
```

---

## Task 4: AuthService 接入 refresh，控制器种 Cookie

**Files:**
- Create: `src/main/java/com/example/taskmanager/dto/AuthSession.java`
- Create: `src/main/java/com/example/taskmanager/component/RefreshTokenCookie.java`
- Create: `src/main/java/com/example/taskmanager/filter/AuthCacheControlFilter.java`
- Modify: `src/main/java/com/example/taskmanager/service/AuthService.java`
- Modify: `src/main/java/com/example/taskmanager/service/impl/AuthServiceImpl.java`
- Modify: `src/main/java/com/example/taskmanager/controller/AuthController.java`
- Modify: `src/main/java/com/example/taskmanager/exception/GlobalExceptionHandler.java`
- Modify: `src/main/resources/application.yml`
- Modify: `.env.example`

- [ ] **Step 1: 写内部返回体**

`src/main/java/com/example/taskmanager/dto/AuthSession.java`：

```java
package com.example.taskmanager.dto;

/**
 * 认证服务的内部返回体
 *
 * response 会原样返回给客户端；refreshToken 只用来写 HttpOnly Cookie，
 * 绝不能出现在 JSON 响应里，所以控制器要拆开，不直接序列化这个对象。
 */
public record AuthSession(LoginResponse response, String refreshToken) {
}
```

- [ ] **Step 2: 改 AuthService 接口**

把 `src/main/java/com/example/taskmanager/service/AuthService.java` 里 `login/register/changePassword/logout` 的签名改成：

```java
    AuthSession login(LoginRequest request);

    AuthSession register(RegisterRequest request);

    AuthSession refresh(String rawRefreshToken);

    void logout(String jti, long ttlSeconds, String rawRefreshToken);

    AuthSession changePassword(Long userId, ChangePasswordRequest request);
```

并加 import：

```java
import com.example.taskmanager.dto.AuthSession;
```

- [ ] **Step 3: 改 AuthServiceImpl**

在字段区加：

```java
    private final RefreshTokenService refreshTokenService;
```

`login` 方法加 `@Transactional`，并在 `loginAttemptService.clear(...)` 之后、`log.info` 之前加清理：

```java
        // 登录成功后顺手清该用户的老行；不放在刷新事务里，避免拉长 FOR UPDATE 临界区
        refreshTokenService.cleanupForUser(user.getId());
```

`login` 和 `register` 的返回改成 `buildAuthSession(user)`。

新增：

```java
    @Override
    // 外层也要 noRollbackFor：rotate 抛异常时如果这里默认回滚，内层提交过的 revokeFamily
    // 会被同一事务一起撤掉。refresh 不写别的东西，抛异常时提交反而才是正确语义。
    @Transactional(noRollbackFor = RefreshTokenException.class)
    public AuthSession refresh(String rawRefreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(rawRefreshToken);
        return new AuthSession(buildLoginResponse(rotation.user()), rotation.rawToken());
    }
```

`logout` 改成：

```java
    @Override
    @Transactional
    public void logout(String jti, long ttlSeconds, String rawRefreshToken) {
        if (jti != null && !jti.isBlank()) {
            try {
                tokenBlacklistService.revoke(jti, ttlSeconds);
            } catch (RuntimeException e) {
                // 黑名单写失败不该让退出失败；access token 最迟 30 分钟后自然过期
                log.warn("注销时写黑名单失败: {}", e.getMessage());
            }
        }
        // 真正让“退出后七天内又回来”失效的是这一步
        refreshTokenService.revokeByRawToken(rawRefreshToken);
        log.info("用户注销成功: jti={}", jti);
    }
```

`changePassword` 最后改成：

```java
        // 其他设备的 refresh 全部作废，再给当前设备开一条新链
        refreshTokenService.revokeAllForUser(userId);
        log.info("修改密码成功: userId={}, newTokenVersion={}", userId, user.getTokenVersion());
        return buildAuthSession(user);
```

`deleteAccount` 在删用户之前加：

```java
        refreshTokenService.deleteAllForUser(userId);
```

`buildLoginResponse` 保持不变，新增：

```java
    private AuthSession buildAuthSession(SysUser user) {
        return new AuthSession(buildLoginResponse(user), refreshTokenService.issue(user.getId()));
    }
```

加 import：

```java
import com.example.taskmanager.dto.AuthSession;
import com.example.taskmanager.exception.RefreshTokenException;
import com.example.taskmanager.service.RefreshTokenService;
```

- [ ] **Step 4: 写 Cookie 组件**

`src/main/java/com/example/taskmanager/component/RefreshTokenCookie.java`：

```java
package com.example.taskmanager.component;

import com.example.taskmanager.config.JwtProperties;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Arrays;

/**
 * refresh Cookie 的读写
 *
 * HttpOnly + SameSite=Strict + Path=/api/auth：
 *   - 前端 JS 读不到长期凭证
 *   - 只在认证接口上发送，不跟任务接口跑
 *   - __Secure- 前缀只在 Secure 打开时使用，本地 HTTP 用普通名
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshTokenCookie {

    private static final String PATH = "/api/auth";

    private final JwtProperties jwtProperties;
    private final Environment environment;

    @PostConstruct
    void validateConfig() {
        JwtProperties.Refresh refresh = jwtProperties.getRefresh();
        if (!refresh.isCookieSecure()) {
            log.warn("refresh Cookie 未启用 Secure，只适合本地 HTTP；生产请设置 COOKIE_SECURE=true");
            boolean prod = Arrays.asList(environment.getActiveProfiles()).contains("prod");
            if (prod) {
                throw new IllegalStateException(
                        "生产 profile 下 jwt.refresh.cookie-secure 必须为 true");
            }
        }
    }

    public String name() {
        JwtProperties.Refresh refresh = jwtProperties.getRefresh();
        return refresh.isCookieSecure() ? "__Secure-" + refresh.getCookieName() : refresh.getCookieName();
    }

    public void write(HttpServletResponse response, String rawToken) {
        JwtProperties.Refresh refresh = jwtProperties.getRefresh();
        ResponseCookie cookie = ResponseCookie.from(name(), rawToken)
                .httpOnly(true)
                .secure(refresh.isCookieSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(Duration.ofDays(refresh.getExpirationDays()))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public void clear(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(name(), "")
                .httpOnly(true)
                .secure(jwtProperties.getRefresh().isCookieSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String cookieName = name();
        return Arrays.stream(cookies)
                .filter(cookie -> cookieName.equals(cookie.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }
}
```

- [ ] **Step 5: 写 Cache-Control 过滤器**

`src/main/java/com/example/taskmanager/filter/AuthCacheControlFilter.java`：

```java
package com.example.taskmanager.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 认证响应禁止缓存
 *
 * 登录/刷新响应里有 access token，代理或浏览器缓存下来等于把凭证留在中间层。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class AuthCacheControlFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        String path = (contextPath == null || contextPath.isEmpty())
                ? uri : uri.substring(contextPath.length());
        return !path.startsWith("/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        filterChain.doFilter(request, response);
    }
}
```

- [ ] **Step 6: 给 RefreshTokenException 加 401 handler**

在 `GlobalExceptionHandler` 加 import 和方法：

```java
import com.example.taskmanager.exception.RefreshTokenException;
import org.springframework.http.HttpStatus;
```

```java
    /**
     * refresh 失败必须是 401，前端拦截器才会清会话跳登录。
     * 和普通业务失败的 200 + code 区分开。
     */
    @ExceptionHandler(RefreshTokenException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<?> handleRefreshTokenException(RefreshTokenException e) {
        return Result.fail(e.getErrorCode(), e.getMessage());
    }
```

- [ ] **Step 7: 改 AuthController**

完整替换成：

```java
package com.example.taskmanager.controller;

import com.example.taskmanager.common.Result;
import com.example.taskmanager.component.RefreshTokenCookie;
import com.example.taskmanager.dto.AuthSession;
import com.example.taskmanager.dto.ChangePasswordRequest;
import com.example.taskmanager.dto.DeleteAccountRequest;
import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.LoginResponse;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.dto.UserProfileResponse;
import com.example.taskmanager.exception.RefreshTokenException;
import com.example.taskmanager.service.AuthService;
import com.example.taskmanager.util.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证控制器
 *
 * 完整路径带 context-path：POST /api/auth/login
 */
@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "认证", description = "登录、注册、当前用户与注销")
public class AuthController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthService authService;
    private final RefreshTokenCookie refreshTokenCookie;
    private final JwtUtil jwtUtil;

    @PostMapping("/login")
    @Operation(summary = "登录", description = "校验用户名密码，返回 JWT，并种 refresh Cookie")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request,
                                       HttpServletResponse response) {
        AuthSession session = authService.login(request);
        refreshTokenCookie.write(response, session.refreshToken());
        return Result.success(session.response());
    }

    @PostMapping("/register")
    @Operation(summary = "注册", description = "创建账号并直接返回 JWT，用户名唯一")
    public Result<LoginResponse> register(@Valid @RequestBody RegisterRequest request,
                                          HttpServletResponse response) {
        AuthSession session = authService.register(request);
        refreshTokenCookie.write(response, session.refreshToken());
        return Result.success(session.response());
    }

    @PostMapping("/refresh")
    @Operation(summary = "刷新 token", description = "用 HttpOnly Cookie 里的 refresh token 换新的 access token")
    public Result<LoginResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        try {
            AuthSession session = authService.refresh(refreshTokenCookie.read(request));
            refreshTokenCookie.write(response, session.refreshToken());
            return Result.success(session.response());
        } catch (RefreshTokenException e) {
            // 死票/重放都把浏览器里的 Cookie 清掉，别让它一直重试
            refreshTokenCookie.clear(response);
            throw e;
        }
    }

    @GetMapping("/me")
    @Operation(summary = "当前用户", description = "返回 token 对应的用户资料，前端用来刷新右上角信息")
    public Result<UserProfileResponse> me(@RequestAttribute("userId") Long userId) {
        return Result.success(authService.getProfile(userId));
    }

    @PostMapping("/logout")
    @Operation(summary = "注销", description = "拉黑 access token，并作废 refresh 会话链")
    public Result<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        String jti = null;
        long ttlSeconds = 0;
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            try {
                // 只认验签通过且未过期的 token；过期/伪造都不往黑名单里塞
                Claims claims = jwtUtil.parseToken(header.substring(BEARER_PREFIX.length()).trim());
                jti = claims.getId();
                ttlSeconds = jwtUtil.getRemainingSeconds(claims);
            } catch (ExpiredJwtException e) {
                // 已经过期，过滤器本来就会拒绝，黑名单没有意义
            } catch (JwtException | IllegalArgumentException e) {
                // 非法 token 直接忽略，refresh 链照常作废
            }
        }
        authService.logout(jti, ttlSeconds, refreshTokenCookie.read(request));
        refreshTokenCookie.clear(response);
        return Result.success();
    }

    @PutMapping("/password")
    @Operation(summary = "修改密码", description = "需要当前密码；改完其他设备上的 token 全部失效，当前设备返回新 token")
    public Result<LoginResponse> changePassword(
            @RequestAttribute("userId") Long userId,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletResponse response) {
        AuthSession session = authService.changePassword(userId, request);
        refreshTokenCookie.write(response, session.refreshToken());
        return Result.success(session.response());
    }

    @DeleteMapping("/account")
    @Operation(summary = "注销账号", description = "不可逆：需要密码和手动输入的用户名，会连同该账号的全部任务一起删除")
    public Result<Void> deleteAccount(
            @RequestAttribute("userId") Long userId,
            @RequestAttribute(value = "jti", required = false) String jti,
            @RequestAttribute(value = "tokenRemainingSeconds", required = false) Long ttlSeconds,
            @Valid @RequestBody DeleteAccountRequest request,
            HttpServletResponse response) {
        authService.deleteAccount(userId, request.getPassword(), request.getUsername(),
                jti, ttlSeconds == null ? 0 : ttlSeconds);
        refreshTokenCookie.clear(response);
        return Result.success();
    }
}
```

- [ ] **Step 8: 改配置**

`src/main/resources/application.yml`：

1. `jwt.expiration-minutes` 从 `120` 改成 `30`，注释改成 access token。
2. `jwt` 下加：

```yaml
  # refresh token：Cookie 里的长期票，7 天滑动，最多活 30 天
  refresh:
    expiration-days: 7
    max-lifetime-days: 30
    grace-seconds: 5
    cookie-name: taskflow-refresh
    cookie-secure: ${COOKIE_SECURE:false}
```

3. `jwt.whitelist` 加两条：

```yaml
    - /auth/refresh
    - /auth/logout
```

- [ ] **Step 9: 补 .env.example**

在文件末尾加：

```
# refresh Cookie 是否带 Secure 属性：本地 HTTP 用 false，生产 HTTPS 必须 true
COOKIE_SECURE=false
```

- [ ] **Step 10: 编译并跑现有测试**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B test
```
Expected: BUILD SUCCESS。现有 66 条应该全过；如果挂，先按真实原因修，别改断言。

- [ ] **Step 11: 提交**

```powershell
git add src/main/java/com/example/taskmanager/dto/AuthSession.java `
        src/main/java/com/example/taskmanager/component/RefreshTokenCookie.java `
        src/main/java/com/example/taskmanager/filter/AuthCacheControlFilter.java `
        src/main/java/com/example/taskmanager/service/AuthService.java `
        src/main/java/com/example/taskmanager/service/impl/AuthServiceImpl.java `
        src/main/java/com/example/taskmanager/controller/AuthController.java `
        src/main/java/com/example/taskmanager/exception/GlobalExceptionHandler.java `
        src/main/resources/application.yml .env.example
git commit -m "feat: 认证接口接上 refresh Cookie

access token 缩到 30 分钟，登录/注册/改密时种 HttpOnly refresh Cookie；
/refresh 走白名单只认 Cookie；/logout 也进白名单，自己验签后再拉黑 jti，
否则 access token 过期后就注销不掉、refresh Cookie 还活着。"
```

---

## Task 5: 前端主动刷新与 401 重放

**Files:**
- Modify: `src/main/resources/static/js/api.js`

- [ ] **Step 1: 改 getToken、加 needsRefresh 和 refreshSession**

在 `api.js` 的 `getToken()` 处，替换成：

```js
  // 本地 expiresAt 只用来决定“该不该提前刷新”，不再直接判死会话。
  // access token 过期后让请求吃 401，再走刷新兜底。
  function getToken() {
    return localStorage.getItem(TOKEN_KEY);
  }

  function needsRefresh() {
    var user = getUser();
    return !!(user && user.expiresAt && Date.now() > user.expiresAt - 60 * 1000);
  }
```

在 `getToken` 后面加：

```js
  var refreshPromise = null;

  // 单飞：同一页面多个请求同时 401，只发一次刷新
  function refreshSession() {
    if (refreshPromise) return refreshPromise;

    refreshPromise = fetch(BASE + "/auth/refresh", {
      method: "POST",
      headers: { Accept: "application/json" },
      credentials: "same-origin"
    })
      .then(async function (response) {
        var text = await response.text();
        var payload = null;
        if (text) {
          try {
            payload = JSON.parse(text);
          } catch (e) {
            payload = null;
          }
        }
        if (!response.ok || !payload || payload.code !== 0 || !payload.data) {
          throw new ApiError(
            (payload && payload.message) || "登录已失效，请重新登录",
            (payload && payload.code) || 30012,
            response.status
          );
        }
        saveSession(payload.data);
        return payload.data;
      })
      .finally(function () {
        refreshPromise = null;
      });

    return refreshPromise;
  }
```

- [ ] **Step 2: 改 request 的前置刷新和 401 处理**

把 `request` 里这段：

```js
    var token = auth ? getToken() : null;
    if (auth && !token) {
      goLogin("登录已失效，请重新登录");
      throw new ApiError("未登录", 30001, 401);
    }
    if (token) headers.Authorization = "Bearer " + token;
```

替换成：

```js
    var token = auth ? getToken() : null;

    // 快过期就主动刷新，别让用户每 30 分钟撞一次“第一个请求等刷新”
    if (auth && token && needsRefresh()) {
      try {
        await refreshSession();
        token = getToken();
      } catch (e) {
        clearSession();
        goLogin(e.message || "登录已失效，请重新登录");
        throw e;
      }
    }

    if (auth && !token) {
      goLogin("登录已失效，请重新登录");
      throw new ApiError("未登录", 30001, 401);
    }
    if (token) headers.Authorization = "Bearer " + token;
```

把 401 那段：

```js
    if (response.status === 401) {
      clearSession();
      goLogin((payload && payload.message) || "登录已失效，请重新登录");
      throw new ApiError((payload && payload.message) || "登录已失效", (payload && payload.code) || 30001, 401);
    }
```

替换成：

```js
    if (response.status === 401 && auth && path !== "/auth/refresh" && !options._retried) {
      // access token 过期：先刷新一次，再重放原请求；刷新失败才真正退出
      try {
        await refreshSession();
        return request(path, Object.assign({}, options, { _retried: true }));
      } catch (e) {
        clearSession();
        goLogin(e.message || "登录已失效，请重新登录");
        throw e;
      }
    }

    if (response.status === 401) {
      clearSession();
      goLogin((payload && payload.message) || "登录已失效，请重新登录");
      throw new ApiError((payload && payload.message) || "登录已失效", (payload && payload.code) || 30001, 401);
    }
```

`request` 的 `options` 会带 `_retried`，fetch 不认识也没关系，只有我们的封装读它。

- [ ] **Step 3: 导出刷新方法，方便调试**

在 `global.TaskApi` 对象里加一行：

```js
    refreshSession: refreshSession,
```

- [ ] **Step 4: 浏览器实测**

Run:
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\dev.ps1
```
Expected:
1. 登录后 Application → Cookies 里有 `taskflow-refresh`，HttpOnly、SameSite=Strict、Path=/api/auth。
2. localStorage 里 `taskflow.token` 的 `expiresIn` 是 1800。
3. 等 access token 过期（或把 localStorage 里的 `expiresAt` 改到过去），刷新页面：`/auth/me` 触发刷新，自动回到工作台，没有跳登录页。
4. 退出登录后 Cookie 消失；再访问 `app.html` 回登录页。

- [ ] **Step 5: 提交**

```powershell
git add src/main/resources/static/js/api.js
git commit -m "feat: 前端接入 refresh 自动续期

access token 快过期时主动刷新，401 只做兜底；同一页面用单飞 promise
避免多个请求同时刷新。退出后本地会话必清，避免残留 Cookie 把页面拉回去。"
```

---

## Task 6: 集成测试（基础路径）

**Files:**
- Create: `src/test/java/com/example/taskmanager/controller/AuthRefreshTest.java`

- [ ] **Step 1: 写测试骨架和工具方法**

```java
package com.example.taskmanager.controller;

import com.example.taskmanager.config.JwtProperties;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.example.taskmanager.util.TokenHashUtil;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * refresh token 集成测试
 *
 * @Transactional 让每个用例回滚；需要模拟“时间过去了”的用例直接改库里的时间字段。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "jwt.refresh.cookie-secure=false"
})
class AuthRefreshTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JwtProperties jwtProperties;

    private final String username = "refresh_" + UUID.randomUUID().toString().replace("-", "");
    private final String password = "refresh123";

    private MvcResult register() throws Exception {
        return mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
    }

    private String tokenOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private Cookie cookieOf(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(jwtProperties.getRefresh().getCookieName());
        assertNotNull(cookie, "响应里应该有 refresh Cookie");
        return cookie;
    }

    private MvcResult refresh(Cookie cookie) throws Exception {
        return mockMvc.perform(post("/auth/refresh").cookie(cookie)).andReturn();
    }

    private long userIdOf(String token) throws Exception {
        String body = mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(body, "$.data.id");
        return id.longValue();
    }
```

- [ ] **Step 2: 登录/刷新/宽限三个用例**

```java
    @Test
    void loginShouldSetHttpOnlyCookieAndNotLeakRefreshToken() throws Exception {
        MvcResult result = register();
        Cookie cookie = cookieOf(result);

        assertEquals("taskflow-refresh", cookie.getName());
        assertEquals("/api/auth", cookie.getPath());
        assertEquals(7 * 24 * 3600, cookie.getMaxAge());
        // MockHttpServletResponse 的 Cookie 不带 SameSite/HttpOnly 标志位，
        // 用 Set-Cookie 头字符串断言
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertNotNull(setCookie);
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("SameSite=Strict"));

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains(cookie.getValue()), "响应体不能带 refresh 原串");
    }

    @Test
    void refreshShouldRotateCookieAndIssueUsableAccessToken() throws Exception {
        MvcResult login = register();
        Cookie first = cookieOf(login);

        MvcResult refreshed = refresh(first);
        assertEquals(200, refreshed.getResponse().getStatus());
        Cookie second = cookieOf(refreshed);
        assertNotEquals(first.getValue(), second.getValue());

        String newToken = tokenOf(refreshed);
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }

    @Test
    void reuseWithinGraceShouldReturnSameNewTokenAndNotFork() throws Exception {
        MvcResult login = register();
        Cookie first = cookieOf(login);

        MvcResult firstRefresh = refresh(first);
        Cookie second = cookieOf(firstRefresh);

        MvcResult secondRefresh = refresh(first);
        Cookie again = cookieOf(secondRefresh);

        assertEquals(second.getValue(), again.getValue(), "宽限期必须拿回同一张新票");

        long userId = userIdOf(tokenOf(login));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE user_id = ? AND rotated_at IS NULL",
                Integer.class, userId));
    }
```

- [ ] **Step 3: 重放、单票过期、家族到期**

```java
    @Test
    void reuseAfterGraceShouldRevokeWholeFamily() throws Exception {
        MvcResult login = register();
        Cookie first = cookieOf(login);
        Cookie second = cookieOf(refresh(first));

        jdbcTemplate.update("UPDATE refresh_token SET rotated_at = ? WHERE token_hash = ?",
                LocalDateTime.now().minusSeconds(6), TokenHashUtil.sha256Hex(first.getValue()));

        MvcResult reused = refresh(first);
        assertEquals(401, reused.getResponse().getStatus());
        assertEquals(Constants.ErrorCode.REFRESH_TOKEN_REUSED,
                JsonPath.read(reused.getResponse().getContentAsString(), "$.code"));

        MvcResult afterRevoke = refresh(second);
        assertEquals(401, afterRevoke.getResponse().getStatus());
        assertEquals(Constants.ErrorCode.REFRESH_SESSION_REVOKED,
                JsonPath.read(afterRevoke.getResponse().getContentAsString(), "$.code"));
    }

    @Test
    void expiredSingleTokenShouldNotKillTheFamily() throws Exception {
        MvcResult login = register();
        Cookie first = cookieOf(login);
        Cookie second = cookieOf(refresh(first));

        jdbcTemplate.update("UPDATE refresh_token SET expires_at = ? WHERE token_hash = ?",
                LocalDateTime.now().minusSeconds(1), TokenHashUtil.sha256Hex(first.getValue()));

        MvcResult expired = refresh(first);
        assertEquals(401, expired.getResponse().getStatus());
        assertEquals(Constants.ErrorCode.REFRESH_TOKEN_INVALID,
                JsonPath.read(expired.getResponse().getContentAsString(), "$.code"));

        // 同 family 的当前票还能用，证明没有连坐
        MvcResult stillWorks = refresh(second);
        assertEquals(200, stillWorks.getResponse().getStatus());
    }

    @Test
    void familyAbsoluteExpiryShouldRevokeFamily() throws Exception {
        MvcResult login = register();
        Cookie first = cookieOf(login);
        Cookie second = cookieOf(refresh(first));

        jdbcTemplate.update("UPDATE refresh_token SET family_expires_at = ? WHERE user_id = ?",
                LocalDateTime.now().minusSeconds(1), userIdOf(tokenOf(login)));

        MvcResult expired = refresh(second);
        assertEquals(401, expired.getResponse().getStatus());
        assertEquals(Constants.ErrorCode.REFRESH_SESSION_REVOKED,
                JsonPath.read(expired.getResponse().getContentAsString(), "$.code"));

        MvcResult again = refresh(second);
        assertEquals(Constants.ErrorCode.REFRESH_SESSION_REVOKED,
                JsonPath.read(again.getResponse().getContentAsString(), "$.code"));
    }
```

- [ ] **Step 4: 缺 Cookie、logout、改密码、禁用、删号、白名单**

```java
    @Test
    void refreshWithoutCookieShouldFailWithInvalid() throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/refresh")).andReturn();
        assertEquals(401, result.getResponse().getStatus());
        assertEquals(Constants.ErrorCode.REFRESH_TOKEN_INVALID,
                JsonPath.read(result.getResponse().getContentAsString(), "$.code"));
    }

    @Test
    void logoutShouldWorkWithoutValidAccessTokenAndKillRefreshChain() throws Exception {
        MvcResult login = register();
        Cookie cookie = cookieOf(login);

        // 不带头也能退出：/auth/logout 已进白名单
        mockMvc.perform(post("/auth/logout").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        MvcResult refreshed = refresh(cookie);
        assertEquals(401, refreshed.getResponse().getStatus());
    }

    @Test
    void changePasswordShouldKillOtherDevicesAndKeepCurrentOne() throws Exception {
        MvcResult firstLogin = register();
        Cookie firstCookie = cookieOf(firstLogin);
        String firstToken = tokenOf(firstLogin);

        // 第二台设备
        MvcResult secondLogin = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn();
        Cookie secondCookie = cookieOf(secondLogin);

        MvcResult changed = mockMvc.perform(put("/auth/password")
                        .header("Authorization", "Bearer " + firstToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"" + password + "\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn();
        Cookie currentCookie = cookieOf(changed);

        MvcResult oldDevice = refresh(secondCookie);
        assertEquals(Constants.ErrorCode.REFRESH_SESSION_REVOKED,
                JsonPath.read(oldDevice.getResponse().getContentAsString(), "$.code"));

        assertEquals(200, refresh(currentCookie).getResponse().getStatus());
    }

    @Test
    void disabledUserShouldBeRejectedAndFamilyRevoked() throws Exception {
        MvcResult login = register();
        Cookie cookie = cookieOf(login);
        long userId = userIdOf(tokenOf(login));

        jdbcTemplate.update("UPDATE sys_user SET status = 0 WHERE id = ?", userId);

        MvcResult result = refresh(cookie);
        assertEquals(401, result.getResponse().getStatus());
        assertEquals(Constants.ErrorCode.UNAUTHORIZED,
                JsonPath.read(result.getResponse().getContentAsString(), "$.code"));

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE user_id = ? AND revoked_at IS NOT NULL",
                Integer.class, userId));
    }

    @Test
    void deleteAccountShouldRemoveRefreshRows() throws Exception {
        MvcResult login = register();
        Cookie cookie = cookieOf(login);
        long userId = userIdOf(tokenOf(login));

        mockMvc.perform(delete("/auth/account")
                        .header("Authorization", "Bearer " + tokenOf(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + password + "\",\"username\":\"" + username + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE user_id = ?", Integer.class, userId));
        // Cookie 清掉了。注意 MockHttpServletResponse 会把 Set-Cookie 头解析成 Cookie 对象，
        // 清 Cookie 写的是空值 + Max-Age=0，所以 getCookie 不会返回 null，别拿 assertNull 断言。
        MvcResult afterDelete = mockMvc.perform(post("/auth/refresh").cookie(cookie)).andReturn();
        Cookie cleared = afterDelete.getResponse().getCookie(jwtProperties.getRefresh().getCookieName());
        assertNotNull(cleared);
        assertEquals("", cleared.getValue());
        assertEquals(0, cleared.getMaxAge());
    }

    @Test
    void whitelistShouldStayExact() throws Exception {
        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.UNAUTHORIZED));

        mockMvc.perform(put("/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"a\",\"newPassword\":\"b\"}"))
                .andExpect(status().isUnauthorized());

        // 能进到控制器，说明 /auth/refresh 确实在白名单里
        mockMvc.perform(post("/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.REFRESH_TOKEN_INVALID));
    }
```

- [ ] **Step 5: 补 import**

在测试类顶部补：

```java
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
```

- [ ] **Step 6: 跑这个测试类**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -Dtest=AuthRefreshTest test
```
Expected: BUILD SUCCESS。失败时先看是时间字段还是 Cookie 路径的问题，不要放宽断言。

- [ ] **Step 7: 提交**

```powershell
git add src/test/java/com/example/taskmanager/controller/AuthRefreshTest.java
git commit -m "test: 覆盖 refresh 轮换、重放和家族作废

把评审最担心的几条钉死：宽限期拿回同一张票、死票只拒绝自己、家族到期
整链作废、logout 不依赖有效 access token、白名单没有变成前缀匹配。"
```

---

## Task 7: 并发刷新测试

**Files:**
- Create: `src/test/java/com/example/taskmanager/service/RefreshTokenConcurrencyTest.java`

- [ ] **Step 1: 写并发用例**

```java
package com.example.taskmanager.service;

import com.example.taskmanager.dto.AuthSession;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 同一张 refresh 票并发刷新
 *
 * 不加 @Transactional：要让两个线程各自拿到真实事务和连接，才能测出 FOR UPDATE。
 */
@SpringBootTest
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = {
        "jwt.secret=test-only-secret-key-0123456789abcdef",
        "jwt.refresh.cookie-secure=false"
})
class RefreshTokenConcurrencyTest {

    @Autowired
    private AuthService authService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final String username = "conc_" + UUID.randomUUID().toString().replace("-", "");

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM refresh_token WHERE user_id IN (SELECT id FROM sys_user WHERE username = ?)", username);
        jdbcTemplate.update("DELETE FROM task WHERE user_id IN (SELECT id FROM sys_user WHERE username = ?)", username);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username = ?", username);
    }

    @Test
    void twoConcurrentRefreshesShouldReturnSameNewToken() throws Exception {
        RegisterRequest request = new RegisterRequest();
        request.setUsername(username);
        request.setPassword("refresh123");
        AuthSession login = authService.register(request);
        String rawToken = login.refreshToken();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<AuthSession> first = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return authService.refresh(rawToken);
            });
            Future<AuthSession> second = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return authService.refresh(rawToken);
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            AuthSession a = first.get(10, TimeUnit.SECONDS);
            AuthSession b = second.get(10, TimeUnit.SECONDS);

            assertEquals(a.refreshToken(), b.refreshToken(),
                    "并发的第二个请求必须从宽限缓存拿回同一张新票");
            assertEquals(1, jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token WHERE user_id = (SELECT id FROM sys_user WHERE username = ?) " +
                            "AND rotated_at IS NULL",
                    Integer.class, username));
        } finally {
            pool.shutdownNow();
        }
    }
}
```

- [ ] **Step 2: 跑并发测试**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -Dtest=RefreshTokenConcurrencyTest test
```
Expected: BUILD SUCCESS。若偶发 30012，说明宽限缓存写到提交之后了，回头检查 `RefreshTokenServiceImpl.rotate` 的顺序。

- [ ] **Step 3: 跑三次确认不飘**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -Dtest=RefreshTokenConcurrencyTest test
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -Dtest=RefreshTokenConcurrencyTest test
D:\_agent\_shared\bin\wrappers\mvn.cmd -q -B -Dtest=RefreshTokenConcurrencyTest test
```
Expected: 三次都 BUILD SUCCESS。

- [ ] **Step 4: 提交**

```powershell
git add src/test/java/com/example/taskmanager/service/RefreshTokenConcurrencyTest.java
git commit -m "test: 验证并发刷新不会分叉

两个线程拿同一张旧票同时刷新，必须从宽限缓存拿到同一张新票，
库里只留一张未轮换的新行；这条会顺手暴露缓存写晚了的时序错误。"
```

---

## Task 8: 全量验证与文档

**Files:**
- Modify: `AGENTS.md`
- Modify: `docs/学习日志.md`（只追加一小段，不动旧内容）

- [ ] **Step 1: 跑全量测试**

Run:
```powershell
D:\_agent\_shared\bin\wrappers\mvn.cmd clean test
```
Expected: BUILD SUCCESS，测试数 = 78（64 + 2 哈希 + 3 缓存 + AuthRefreshTest 10 + 并发 1；以实际输出为准，写进 AGENTS.md 时用真实数字）。

- [ ] **Step 2: 真机验收**

Run:
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\dev.ps1
```
Expected:
1. `/api/` 登录，响应 `expiresIn=1800`，Set-Cookie 里有 `taskflow-refresh`。
2. `/api/app.html` 正常使用。
3. 等 access token 过期后刷新页面，自动续期。
4. 退出登录后 Cookie 消失，refresh 接口再调用返回 401。
5. 把 `jwt.refresh.cookie-secure` 临时改成 true 在 HTTP 下登录，Cookie 不会被浏览器保存（`__Secure-` 前缀生效），改回 false 恢复正常。

- [ ] **Step 3: 更新 AGENTS.md**

在「现在到哪了」补一句：

```
refresh token 已接上：access 30 分钟，refresh 7 天滑动、30 天家族上限，HttpOnly Cookie + 轮换 + 5 秒宽限 + 重放检测；测试 xx/xx。
```

在「怎么跑」的数据库迁移列表加 V4：

```
# refresh 会话表（可重复执行）：V4__create_refresh_token.sql
#   mysql -uroot -p -D task_manager -e "source src\main\resources\db\migration\V4__create_refresh_token.sql"
```

在「别破坏的东西」加：

```
- **refresh 会话**：`RefreshTokenServiceImpl.rotate` 必须先 `SELECT ... FOR UPDATE`，再条件更新 + 插新行，宽限缓存必须在事务提交前写；顺序改了并发测试会飘。单张票 `expires_at` 过期只回 30012，不作废 family；`family_expires_at` 到期才回 30014 整链作废。
- **Cookie**：`Path=/api/auth` + `HttpOnly` + `SameSite=Strict`；`cookie-secure=true` 时名字自动加 `__Secure-`。生产必须 `COOKIE_SECURE=true`，prod profile 下为 false 会启动失败。
- **白名单**：`JwtAuthFilter` 是 `AntPathMatcher` 精确匹配，`/auth/refresh`、`/auth/logout` 是逐条加的；别改成 `startsWith("/auth")`。
```

在「下一步」删掉 token 刷新，改成：

```
- refresh 已完成；剩下 MySQL 5.7 升 8.x、登录限流加 IP 维度。
```

在「进度」最后加：

```
### 2026-11-07 refresh token 轮换
- access token 缩到 30 分钟；新增 HttpOnly refresh Cookie、`/auth/refresh`、轮换 + 5 秒宽限 + 重放检测、30 天家族绝对寿命；logout 白名单化并验签
- 结果：`mvn clean test` xx/xx；浏览器实测登录、过期自动续期、退出清 Cookie、重放 30013
- 下一步：MySQL 5.7 升 8.x，或给登录限流补 IP 维度
```

- [ ] **Step 4: 追加学习日志**

在 `docs/学习日志.md` 末尾加：

```
## 2026-11-07 refresh token 轮换

- REPEATABLE READ 下普通 SELECT 是快照读，并发刷新会双花；必须 SELECT ... FOR UPDATE。
- 宽限缓存要写在事务提交前，否则第二个请求拿到锁后读到空缓存。
- 单张票过期不作废整链，家族绝对寿命到期才作废；错误码 30012/30013/30014 分开。
```

- [ ] **Step 5: 提交**

```powershell
git add AGENTS.md docs/学习日志.md
git commit -m "docs: 记录 refresh token 设计与验收结果

补迁移命令、并发/过期语义的维护约束和真机验收结果，下一个人不用重新踩
FOR UPDATE 和缓存写序的坑。"
git push origin main
```

---

## 自检清单

- [ ] `mvn clean test` 全绿，测试数写进 AGENTS.md 的是真实数字。
- [ ] `RefreshTokenServiceImpl.rotate` 和 `AuthServiceImpl.refresh` 都带 `@Transactional(noRollbackFor = RefreshTokenException.class)`。去掉这两处，"30013 之后同链应回 30014"和"禁用后整链作废"会红——作废语句被回滚了。
- [ ] V4 在干净库 `task_manager_verify` 上连续执行两次不报错。
- [ ] 并发测试连跑三次不飘。
- [ ] 浏览器实测：登录有 Cookie、过期自动续期、退出清 Cookie、重放 30013。
- [ ] `AGENTS.md` 的「下一步」不再写 token 刷新。
- [ ] `git log` 每个提交只做一件事，提交信息写清为什么。
