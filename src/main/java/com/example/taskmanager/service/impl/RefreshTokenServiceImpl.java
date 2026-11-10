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
import java.util.List;
import java.util.UUID;

/**
 * refresh token 实现
 *
 * 轮换的临界区顺序不能变：
 *   1. selectByHashForUpdate 锁行
 *   2. 条件更新旧行 + 插新行
 *   3. 提交前写宽限缓存
 * 缓存放到提交之后，会精确制造"第二个请求拿到锁后读不到缓存"的窗口。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** 32 字节 = 256 位，Base64URL 后 43 个字符 */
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

        // 单张票过期不是失窃信号：只拒绝这一张，不作废家族。
        // 拿一张死票就能把活跃会话踢下线，等于白送一个 DoS。
        if (token.getExpiresAt().isBefore(now)) {
            throw invalid();
        }

        // 家族绝对寿命到期才整链作废：30 天上限本来就是这个语义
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
            // 正常情况下有 FOR UPDATE 不会走到这里；真走到说明锁策略被破坏了，按已轮换处理
            RefreshToken current = refreshTokenMapper.selectByHashForUpdate(tokenHash);
            if (current == null) {
                throw invalid();
            }
            return handleRotated(current, user, now);
        }

        String newRawToken = newRawToken();
        refreshTokenMapper.insert(RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(TokenHashUtil.sha256Hex(newRawToken))
                .familyId(token.getFamilyId())
                .createdAt(now)
                .expiresAt(now.plusDays(jwtProperties.getRefresh().getExpirationDays()))
                .familyExpiresAt(token.getFamilyExpiresAt())
                .build());

        // 必须在事务提交前写缓存；数据库最终回滚时再把缓存清掉
        refreshGraceCache.put(token.getFamilyId(), newRawToken);
        evictGraceOnRollback(token.getFamilyId());

        return new Rotation(user, newRawToken);
    }

    /**
     * 处理"这张票已经被换过"的情况
     *
     * 宽限期内把同一张新票再交回去；超过宽限期按重放处理，整链作废。
     */
    private Rotation handleRotated(RefreshToken token, SysUser user, LocalDateTime now) {
        // 用毫秒比较：Duration.getSeconds() 是截断的，5.9 秒会算成 5，
        // 把宽限悄悄放宽到接近 6 秒，边界测试也就飘了。
        long elapsedMillis = Duration.between(token.getRotatedAt(), now).toMillis();
        long graceMillis = jwtProperties.getRefresh().getGraceSeconds() * 1000;

        if (elapsedMillis <= graceMillis) {
            String cached = refreshGraceCache.get(token.getFamilyId());
            if (cached == null) {
                // 缓存没命中（Redis 挂了或 key 已淘汰）：不清链，避免误伤其他标签页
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
        List<String> familyIds = refreshTokenMapper.selectFamilyIdsByUserId(userId);
        refreshTokenMapper.revokeAllByUserId(userId, LocalDateTime.now());
        familyIds.forEach(refreshGraceCache::evict);
    }

    @Override
    @Transactional
    public void deleteAllForUser(Long userId) {
        List<String> familyIds = refreshTokenMapper.selectFamilyIdsByUserId(userId);
        refreshTokenMapper.deleteByUserId(userId);
        familyIds.forEach(refreshGraceCache::evict);
    }

    @Override
    @Transactional
    public void cleanupForUser(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        // 作废满一个滑动周期（7 天）就没必要再留着：它已经不可能被宽限命中
        LocalDateTime revokedBefore = now.minusDays(jwtProperties.getRefresh().getExpirationDays());
        refreshTokenMapper.deleteStaleByUserId(userId, now, revokedBefore);
    }

    @Override
    @Transactional
    public int cleanupExpired(int batchSize) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime revokedBefore = now.minusDays(jwtProperties.getRefresh().getExpirationDays());
        return refreshTokenMapper.deleteStale(now, revokedBefore, batchSize);
    }

    /**
     * 事务没提交成功就把刚写的宽限缓存删掉
     *
     * 否则 Redis 里会留一张指向不存在行的票，宽限路径把死票返给客户端。
     */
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
