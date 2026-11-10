package com.example.taskmanager.controller;

import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.common.Result;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.dto.CreateTaskRequest;
import com.example.taskmanager.dto.DeleteTaskRequest;
import com.example.taskmanager.dto.UpdateTaskRequest;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.mapper.TaskMapper;
import com.example.taskmanager.service.TaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * 任务管理控制器
 * 
 * RESTful API 设计规范：
 *   GET    /api/tasks          - 分页查询列表
 *   GET    /api/tasks/{id}     - 查询单个
 *   POST   /api/tasks          - 创建
 *   PUT    /api/tasks/{id}     - 更新
 *   DELETE /api/tasks/{id}     - 删除
 *   PUT    /api/tasks/{id}/status - 更新状态
 * 
 * 统一返回格式：Result<T>
 * 统一异常处理：GlobalExceptionHandler
 * 参数校验：@Valid + JSR-380 注解
 * 
 * @Validated 开启方法级参数校验
 * @RequiredArgsConstructor 构造器注入
 * @Slf4j 日志
 */
@Slf4j
@Validated
@RestController
@RequestMapping("/tasks")
@RequiredArgsConstructor
@Tag(name = "任务管理接口", description = "任务的增删改查与状态流转")
public class TaskController {

    private final TaskService taskService;

    /**
     * 创建任务
     * 
     * @param userId 当前登录用户ID（由 JwtAuthFilter 解析 token 后写入 request）
     * @param task 任务对象（需包含 title，可选 description、priority）
     * @return 创建后的任务（含 ID、时间戳）
     */
    @PostMapping
    @Operation(summary = "创建任务", description = "创建新任务，状态默认待办，优先级默认中；任务自动归属当前登录用户")
    public Result<Task> create(
            @RequestAttribute("userId") Long userId,
            @Valid @RequestBody CreateTaskRequest request) {
        log.info("创建任务请求: userId={}, title={}", userId, request.getTitle());
        Task task = Task.builder()
                .title(request.getTitle())
                .description(request.getDescription())
                .priority(request.getPriority())
                .build();
        Task created = taskService.create(userId, task);
        return Result.success(created);
    }

    /**
     * 根据 ID 查询任务
     * 
     * @param userId 当前登录用户ID
     * @param id 任务ID
     * @return 任务详情（只能是自己的任务）
     */
    @GetMapping("/{id}")
    @Operation(summary = "查询任务详情", description = "根据 ID 查询单个任务详情，只能查自己的任务")
    public Result<Task> getById(
            @RequestAttribute("userId") Long userId,
            @Parameter(description = "任务ID", required = true, example = "1")
            @PathVariable @NotNull @Min(1) Long id) {
        log.debug("查询任务请求: userId={}, id={}", userId, id);
        Task task = taskService.getById(userId, id);
        return Result.success(task);
    }

    /**
     * 更新任务
     * 
     * @param userId 当前登录用户ID
     * @param id 任务ID
     * @param task 任务对象（需包含 id，其他字段选填）
     * @return 更新后的任务
     */
    @PutMapping("/{id}")
    @Operation(summary = "更新任务", description = "更新任务信息，仅更新非空字段，只能改自己的任务；把高优先级降成低/中要在请求体里带 password")
    public Result<Task> update(
            @RequestAttribute("userId") Long userId,
            @Parameter(description = "任务ID", required = true, example = "1")
            @PathVariable @NotNull @Min(1) Long id,
            @Valid @RequestBody UpdateTaskRequest request) {
        log.info("更新任务请求: userId={}, id={}", userId, id);
        Task task = Task.builder()
                .id(id)
                .title(request.getTitle())
                .description(request.getDescription())
                .status(request.getStatus())
                .priority(request.getPriority())
                .build();
        Task updated = taskService.update(userId, task, request.getPassword());
        return Result.success(updated);
    }

    /**
     * 删除任务
     *
     * 任何状态的任务都能删。已完成的任务额外要求登录密码：
     * 密码放在请求体而不是查询参数里，免得被访问日志、浏览器历史记下来。
     *
     * @param userId 当前登录用户ID
     * @param id 任务ID
     * @param request 删除请求，仅删除高优先级任务时需要 password
     * @return 空结果
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "删除任务", description = "任何状态都能删；删除高优先级任务需要在请求体里带当前账号密码，低/中优先级不校验密码；只能删自己的任务")
    public Result<Void> delete(
            @RequestAttribute("userId") Long userId,
            @Parameter(description = "任务ID", required = true, example = "1")
            @PathVariable @NotNull @Min(1) Long id,
            @Valid @RequestBody(required = false) DeleteTaskRequest request) {
        String password = request == null ? null : request.getPassword();
        log.info("删除任务请求: userId={}, id={}, 带密码={}", userId, id, password != null);
        taskService.delete(userId, id, password);
        return Result.success();
    }

    /**
     * 分页查询任务列表
     * 
     * @param userId 当前登录用户ID
     * @param pageNum 页码（默认1，最小1）
     * @param pageSize 每页条数（默认10，最大100）
     * @param status 状态筛选（可选：0=待办, 1=进行中, 2=已完成）
     * @return 分页结果
     */
    @GetMapping
    @Operation(summary = "分页查询任务列表", description = "只返回当前用户的任务，支持按状态筛选，按创建时间倒序")
    public Result<PageResult<Task>> list(
            @RequestAttribute("userId") Long userId,
            @Parameter(description = "页码", example = "1")
            @RequestParam(defaultValue = "1") @Min(1) @Max(Constants.Page.MAX_PAGE_NUM) int pageNum,
            @Parameter(description = "每页条数", example = "10")
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int pageSize,
            @Parameter(description = "状态筛选", example = "0")
            @RequestParam(required = false) Integer status) {
        log.debug("分页查询请求: userId={}, pageNum={}, pageSize={}, status={}", userId, pageNum, pageSize, status);
        PageResult<Task> page = taskService.list(userId, pageNum, pageSize, status);
        return Result.success(page);
    }

    /**
     * 更新任务状态
     * 
     * 专门用于状态流转，支持：
     *   待办(0) → 进行中(1)
     *   进行中(1) → 已完成(2)
     * 
     * @param userId 当前登录用户ID
     * @param id 任务ID
     * @param status 新状态（0=待办, 1=进行中, 2=已完成）
     * @return 更新后的任务
     */
    @PutMapping("/{id}/status")
    @Operation(summary = "更新任务状态", description = "状态流转：待办→进行中→已完成，不可逆向/跨级跳跃，只能改自己的任务")
    public Result<Task> updateStatus(
            @RequestAttribute("userId") Long userId,
            @Parameter(description = "任务ID", required = true, example = "1")
            @PathVariable @NotNull @Min(1) Long id,
            @Parameter(description = "新状态", required = true, example = "1", schema = @io.swagger.v3.oas.annotations.media.Schema(allowableValues = {"0", "1", "2"}))
            @RequestParam @NotNull @Min(0) @Max(2) Integer status) {
        log.info("更新任务状态请求: userId={}, id={}, newStatus={}", userId, id, status);
        Task updated = taskService.updateStatus(userId, id, status);
        return Result.success(updated);
    }

    /**
     * 获取任务状态统计
     * 
     * 用于仪表盘展示当前用户各状态任务数量
     * 
     * @param userId 当前登录用户ID
     * @return 状态统计列表
     */
    @GetMapping("/statistics")
    @Operation(summary = "获取任务状态统计", description = "统计当前用户各状态任务数量")
    public Result<List<TaskMapper.StatusCount>> getStatistics(
            @RequestAttribute("userId") Long userId) {
        log.debug("获取状态统计请求: userId={}", userId);
        List<TaskMapper.StatusCount> stats = taskService.getStatusStatistics(userId);
        return Result.success(stats);
    }
}