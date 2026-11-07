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

    /** refresh token 原串的 SHA-256 十六进制 */
    private String tokenHash;

    /** 会话链 UUID：一次登录一条链，刷新只在链内换票 */
    private String familyId;

    private LocalDateTime createdAt;

    /** 滑动过期时间，每次轮换重新 +7 天 */
    private LocalDateTime expiresAt;

    /** 家族绝对过期时间，登录时 +30 天，轮换只复制不延长 */
    private LocalDateTime familyExpiresAt;

    private LocalDateTime rotatedAt;

    private LocalDateTime revokedAt;
}
