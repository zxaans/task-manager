package com.example.taskmanager.controller;

import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.common.Result;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.dto.NotificationView;
import com.example.taskmanager.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 站内通知
 *
 * 全部走登录态：userId 由 JwtAuthFilter 挂到 request 上，不接受前端传入。
 */
@Slf4j
@Validated
@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
@Tag(name = "站内通知", description = "提醒列表、未读数与已读标记")
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    @Operation(summary = "通知列表", description = "按创建时间倒序，默认每页 20 条、上限 50")
    public Result<PageResult<NotificationView>> list(
            @RequestAttribute("userId") Long userId,
            @Parameter(description = "页码", example = "1")
            @RequestParam(defaultValue = "1") @Min(1) @Max(Constants.Page.MAX_PAGE_NUM) int pageNum,
            @Parameter(description = "每页条数", example = "20")
            @RequestParam(defaultValue = "20") @Min(1) @Max(Constants.Notification.MAX_PAGE_SIZE) int pageSize,
            @Parameter(description = "只看未读", example = "false")
            @RequestParam(defaultValue = "false") boolean unreadOnly) {
        return Result.success(notificationService.list(userId, pageNum, pageSize, unreadOnly));
    }

    @GetMapping("/unread-count")
    @Operation(summary = "未读数", description = "铃铛徽章用；返回 data.count")
    public Result<Map<String, Integer>> unreadCount(@RequestAttribute("userId") Long userId) {
        return Result.success(Map.of("count", notificationService.unreadCount(userId)));
    }

    @PostMapping("/{id}/read")
    @Operation(summary = "标记已读", description = "已读再调是幂等成功，不改原时间")
    public Result<Void> markRead(
            @RequestAttribute("userId") Long userId,
            @PathVariable @NotNull @Min(1) Long id) {
        notificationService.markRead(userId, id);
        return Result.success();
    }

    @PostMapping("/read-all")
    @Operation(summary = "全部标已读", description = "只动未读行")
    public Result<Void> markAllRead(@RequestAttribute("userId") Long userId) {
        notificationService.markAllRead(userId);
        return Result.success();
    }
}
