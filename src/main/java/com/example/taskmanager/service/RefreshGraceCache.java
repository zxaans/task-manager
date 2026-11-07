package com.example.taskmanager.service;

/**
 * refresh 轮换的并发宽限缓存
 *
 * 只存"这条 family 当前最新的 refresh 原串"，TTL 由 jwt.refresh.grace-seconds 决定。
 * 它不是会话存储：会话状态在 MySQL，这里只是并发刷新时把同一张新票交回给第二个请求。
 *
 * 生产实现走 Redis；Redis 不可用时 put 尽力而为、get 返回 null，
 * 宽限路径退化为 30012，而不是误判成重放去作废整条链。
 */
public interface RefreshGraceCache {

    /**
     * 记下这条 family 刚签发的新票
     *
     * 必须在刷新事务提交之前调用：第二个并发请求要等行锁释放，
     * 缓存写晚了它就会读到空值。
     */
    void put(String familyId, String rawToken);

    /**
     * 取这条 family 的当前新票
     *
     * @return refresh 原串；不存在、已过期或 Redis 不可用时返回 null
     */
    String get(String familyId);

    /** 链作废或登出时删掉，尽力而为，删不掉也会自然过期 */
    void evict(String familyId);
}
