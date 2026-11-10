package com.example.taskmanager.service;

import com.example.taskmanager.entity.SysUser;

/**
 * refresh token 的签发、轮换、作废
 *
 * 会话状态全在 MySQL；RefreshGraceCache 只负责几秒的并发交接。
 */
public interface RefreshTokenService {

    /**
     * 新建一条 family，返回 refresh 原串
     *
     * 调用方负责把原串写进 HttpOnly Cookie，绝不能放进 JSON 响应体。
     *
     * @param userId 用户 ID
     * @return refresh 原串（库中只存哈希）
     */
    String issue(Long userId);

    /**
     * 轮换：旧票换新票
     *
     * @param rawToken Cookie 里的 refresh 原串
     * @return 用户实体和新原串
     * @throws com.example.taskmanager.exception.RefreshTokenException 票无效、单票过期、链作废或检测到重放
     */
    Rotation rotate(String rawToken);

    /**
     * 按原串作废整条 family；找不到就忽略
     * 注销接口用，不要求 access token 仍然有效
     */
    void revokeByRawToken(String rawToken);

    /** 改密码/禁用：作废该用户全部 family，并尽力清掉宽限缓存 */
    void revokeAllForUser(Long userId);

    /** 注销账号：删除该用户所有 refresh 记录，并尽力清掉宽限缓存 */
    void deleteAllForUser(Long userId);

    /** 登录成功后清理该用户的过期/老作废行 */
    void cleanupForUser(Long userId);

    /**
     * 全局清理过期/老作废行，定时任务用
     *
     * @param batchSize 单次 DELETE 的上限
     * @return 实际删除行数；小于 batchSize 说明这轮已经清干净
     */
    int cleanupExpired(int batchSize);

    /**
     * 轮换结果
     *
     * @param user       票对应的用户（过滤器查过一次，这里顺手返回，省一次查询）
     * @param rawToken   新的 refresh 原串；宽限命中时是上一张新票的同一串
     */
    record Rotation(SysUser user, String rawToken) {
    }
}
