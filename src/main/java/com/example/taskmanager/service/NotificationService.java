package com.example.taskmanager.service;

import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.dto.NotificationView;

/**
 * 站内通知
 *
 * 写入只发生在扫描任务里（到点提醒、过期作废），这里负责读和标记。
 */
public interface NotificationService {

    /**
     * 分页查询当前用户的通知
     *
     * @param unreadOnly 只看未读
     */
    PageResult<NotificationView> list(Long userId, int pageNum, int pageSize, boolean unreadOnly);

    /** 未读数量，铃铛用 */
    int unreadCount(Long userId);

    /**
     * 标记单条已读
     *
     * 已读再调是幂等成功，不改原时间；不是自己的通知按不存在处理。
     */
    void markRead(Long userId, Long id);

    /** 全部标已读 */
    void markAllRead(Long userId);

    /** 注销账号时清空该用户全部通知 */
    void deleteAllForUser(Long userId);

    /**
     * 改提醒时间/清空提醒时，删掉该任务未读的旧提醒
     *
     * 只删 type = TASK_REMIND 的未读，避免误伤别的通知类型。
     */
    void deleteUnreadForTask(Long userId, Long taskId);

    /**
     * 90 天清理，分批删
     *
     * @param batchSize 单次上限
     * @return 本批实际删除行数
     */
    int cleanupExpired(int batchSize);
}
