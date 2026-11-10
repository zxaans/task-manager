package com.example.taskmanager.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.taskmanager.entity.Notification;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 通知数据访问接口
 *
 * 所有查询与更新都必须带 userId，越权在 SQL 层就被挡掉。
 */
public interface NotificationMapper {

    /**
     * 插入通知，撞唯一键当没发生
     *
     * 多实例同时扫描同一行时，靠 uk_user_dedup 兜底，谁先插谁算。
     *
     * @param notification 通知实体
     * @return 影响行数（冲突时可能是 0 或 1，调用方不看）
     */
    int insertIgnore(Notification notification);

    /**
     * 分页查询当前用户的通知
     *
     * @param page       分页对象
     * @param userId     当前用户
     * @param unreadOnly true 只看未读
     */
    IPage<Notification> selectPage(IPage<Notification> page,
                                   @Param("userId") Long userId,
                                   @Param("unreadOnly") boolean unreadOnly);

    /** 未读数，走 idx_user_unread */
    int countUnread(@Param("userId") Long userId);

    /** 按去重键查是否已经发过，扫描用它跳过重复写入 */
    int countByDedup(@Param("userId") Long userId, @Param("dedupKey") String dedupKey);

    /** 按 ID 查自己的通知，不存在或不属于自己返回 null */
    Notification selectById(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 标记单条已读
     *
     * 带 read_at IS NULL：已读再点不改时间，天然幂等。
     *
     * @return 影响行数；0 表示已读过或不属于自己
     */
    int markRead(@Param("id") Long id,
                 @Param("userId") Long userId,
                 @Param("now") LocalDateTime now);

    /** 全部标已读，只动未读行 */
    int markAllRead(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    /** 注销账号时物理删除该用户全部通知 */
    int deleteByUserId(@Param("userId") Long userId);

    /**
     * 删除某任务下未读的普通提醒
     *
     * 带 type 条件：以后加别的通知类型时，不会把不相关的未读一起清掉。
     */
    int deleteUnreadByTask(@Param("userId") Long userId,
                           @Param("taskId") Long taskId,
                           @Param("type") String type);

    /**
     * 90 天清理：按创建时间删，未读也照删
     *
     * 分批删，避免长事务锁表。
     */
    int deleteCreatedBefore(@Param("cutoff") LocalDateTime cutoff,
                            @Param("limit") int limit);
}
