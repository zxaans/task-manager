package com.example.taskmanager.mapper;

import com.example.taskmanager.entity.RefreshToken;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * refresh_token 表访问接口
 *
 * 刷新链路第一条 SQL 必须是 selectByHashForUpdate：
 * MySQL REPEATABLE READ 下普通 SELECT 是快照读，锁不住并发轮换。
 */
public interface RefreshTokenMapper {

    /**
     * 新增一张票
     *
     * @param token 用户、哈希、链、三个时间都已填好
     * @return 影响行数
     */
    int insert(RefreshToken token);

    /**
     * 按哈希查票，不加锁
     * 只给"按原串作废"这种非临界路径用
     */
    RefreshToken selectByHash(@Param("tokenHash") String tokenHash);

    /**
     * 按哈希查票并锁行
     * 刷新事务的第一条语句，同一张票的并发请求会被串行化
     */
    RefreshToken selectByHashForUpdate(@Param("tokenHash") String tokenHash);

    /**
     * 标记旧票已轮换
     * 带 rotated_at IS NULL 条件，影响行数为 0 说明已经被别的请求换掉了
     *
     * @return 影响行数，调用方必须校验是否为 1
     */
    int markRotated(@Param("id") Long id, @Param("rotatedAt") LocalDateTime rotatedAt);

    /** 作废整条会话链 */
    int revokeFamily(@Param("familyId") String familyId, @Param("revokedAt") LocalDateTime revokedAt);

    /** 作废某个用户的全部会话链（改密码、禁用） */
    int revokeAllByUserId(@Param("userId") Long userId, @Param("revokedAt") LocalDateTime revokedAt);

    /** 注销账号时物理删除该用户全部记录 */
    int deleteByUserId(@Param("userId") Long userId);

    /**
     * 清理该用户的过期/老作废行
     *
     * 条件必须同时看 expires_at 和 family_expires_at：day-29 刷出来的行
     * expires_at 到 day-36，但家族 day-30 就死了，只看前者要多留 6 天。
     *
     * @param revokedBefore 早于这个时刻被作废的行才算可清
     */
    int deleteStaleByUserId(@Param("userId") Long userId,
                            @Param("now") LocalDateTime now,
                            @Param("revokedBefore") LocalDateTime revokedBefore);

    /**
     * 全局清理过期/老作废行，定时任务用
     *
     * 带 LIMIT 是为了分批删：一次删太多会长时间持锁，阻塞白天的刷新请求。
     * 调用方循环到影响行数小于 limit 为止。
     *
     * @param limit 单次最多删多少行
     */
    int deleteStale(@Param("now") LocalDateTime now,
                    @Param("revokedBefore") LocalDateTime revokedBefore,
                    @Param("limit") int limit);

    /** 取该用户的全部链 ID，用于顺手清宽限缓存 */
    List<String> selectFamilyIdsByUserId(@Param("userId") Long userId);
}
