package com.example.taskmanager.service;

/**
 * token 黑名单
 *
 * JWT 是自包含的，服务端不存 session，所以"注销"只能靠额外记一笔：
 * 把这张 token 的 jti 写进黑名单，校验时先看签名、再看黑名单。
 *
 * 抽成接口是为了测试能换成内存实现，生产实现固定走 Redis。
 */
public interface TokenBlacklistService {

    /**
     * 注销一张 token
     *
     * @param jti        token 唯一编号
     * @param ttlSeconds 黑名单保留时间，必须与 token 剩余寿命对齐
     */
    void revoke(String jti, long ttlSeconds);

    /**
     * 判断 token 是否已被注销
     *
     * @param jti token 唯一编号
     * @return true=已注销
     */
    boolean isRevoked(String jti);
}
