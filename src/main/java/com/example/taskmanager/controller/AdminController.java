package com.example.taskmanager.controller;

import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.common.Result;
import com.example.taskmanager.dto.admin.AdminUserView;
import com.example.taskmanager.dto.admin.ResetPasswordResponse;
import com.example.taskmanager.dto.admin.ResetRecoveryCodeResponse;
import com.example.taskmanager.dto.admin.UpdateUserStatusRequest;
import com.example.taskmanager.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理后台
 *
 * 权限由 AdminInterceptor 统一校验（/admin/**），这里不重复写角色判断。
 * 响应里有临时密码和恢复码明文，AuthCacheControlFilter 会把 /admin/ 也标成 no-store。
 */
@Slf4j
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
@Tag(name = "管理后台", description = "用户列表、重置密码、重置恢复码、启用禁用")
public class AdminController {

    private final AdminService adminService;

    @GetMapping("/users")
    @Operation(summary = "用户列表", description = "分页 + 用户名/昵称搜索 + 状态筛选；只返回账号元数据与任务数")
    public Result<PageResult<AdminUserView>> list(@RequestParam(defaultValue = "1") int pageNum,
                                                  @RequestParam(defaultValue = "10") int pageSize,
                                                  @RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) Integer status) {
        return Result.success(adminService.pageUsers(pageNum, pageSize, keyword, status));
    }

    @PostMapping("/users/{id}/reset-password")
    @Operation(summary = "重置密码", description = "返回一次性临时密码；用户下次登录必须改密，所有旧会话失效")
    public Result<ResetPasswordResponse> resetPassword(@PathVariable("id") Long id,
                                                       @RequestAttribute("userId") Long operatorId) {
        return Result.success(adminService.resetPassword(operatorId, id));
    }

    @PostMapping("/users/{id}/reset-recovery-code")
    @Operation(summary = "重置恢复码", description = "返回一次性新恢复码；旧码立即作废")
    public Result<ResetRecoveryCodeResponse> resetRecoveryCode(@PathVariable("id") Long id,
                                                               @RequestAttribute("userId") Long operatorId) {
        return Result.success(adminService.resetRecoveryCode(operatorId, id));
    }

    @PutMapping("/users/{id}/status")
    @Operation(summary = "启用/禁用账号", description = "不能禁用自己；禁用后对方所有会话立刻失效")
    public Result<Void> updateStatus(@PathVariable("id") Long id,
                                     @Valid @RequestBody UpdateUserStatusRequest request,
                                     @RequestAttribute("userId") Long operatorId) {
        adminService.updateStatus(operatorId, id, request.getStatus());
        return Result.success();
    }
}
