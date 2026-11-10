package com.example.taskmanager.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.dto.NotificationView;
import com.example.taskmanager.entity.Notification;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.mapper.NotificationMapper;
import com.example.taskmanager.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 通知读与标记
 *
 * 写入不在这个类里：只有扫描任务会写通知，读写分开省得互相牵连。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private final NotificationMapper notificationMapper;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public PageResult<NotificationView> list(Long userId, int pageNum, int pageSize, boolean unreadOnly) {
        validateUserId(userId);
        int safePageNum = Math.max(1, pageNum);
        int safePageSize = Math.min(Math.max(1, pageSize), Constants.Notification.MAX_PAGE_SIZE);

        Page<Notification> page = new Page<>(safePageNum, safePageSize);
        IPage<Notification> result = notificationMapper.selectPage(page, userId, unreadOnly);

        List<NotificationView> views = result.getRecords().stream()
                .map(NotificationView::of)
                .toList();

        return PageResult.<NotificationView>builder()
                .list(views)
                .pageNum((int) result.getCurrent())
                .pageSize((int) result.getSize())
                .build()
                .withTotal(result.getTotal());
    }

    @Override
    @Transactional(readOnly = true)
    public int unreadCount(Long userId) {
        validateUserId(userId);
        return notificationMapper.countUnread(userId);
    }

    @Override
    @Transactional
    public void markRead(Long userId, Long id) {
        validateUserId(userId);
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "通知ID不能为空");
        }

        // 先判存在：0 行既可能是"已经读过"，也可能是"不是你的"，两种情况要分开
        if (notificationMapper.selectById(id, userId) == null) {
            throw new BusinessException(Constants.ErrorCode.NOT_FOUND, "通知不存在");
        }

        // 已读再点：条件更新 0 行，不改原时间，幂等成功
        notificationMapper.markRead(id, userId, LocalDateTime.now(clock));
    }

    @Override
    @Transactional
    public void markAllRead(Long userId) {
        validateUserId(userId);
        int rows = notificationMapper.markAllRead(userId, LocalDateTime.now(clock));
        log.debug("全部标已读: userId={}, rows={}", userId, rows);
    }

    @Override
    @Transactional
    public void deleteAllForUser(Long userId) {
        int rows = notificationMapper.deleteByUserId(userId);
        log.info("注销账号清理通知: userId={}, rows={}", userId, rows);
    }

    @Override
    @Transactional
    public void deleteUnreadForTask(Long userId, Long taskId) {
        if (taskId == null) {
            return;
        }
        int rows = notificationMapper.deleteUnreadByTask(
                userId, taskId, Constants.NotificationType.TASK_REMIND);
        if (rows > 0) {
            log.debug("清理旧提醒通知: userId={}, taskId={}, rows={}", userId, taskId, rows);
        }
    }

    @Override
    @Transactional
    public int cleanupExpired(int batchSize) {
        int safeBatch = Math.max(1, batchSize);
        LocalDateTime cutoff = LocalDateTime.now(clock)
                .minusDays(Constants.Reminder.RETENTION_DAYS);
        return notificationMapper.deleteCreatedBefore(cutoff, safeBatch);
    }

    private void validateUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "当前用户信息缺失");
        }
    }
}
