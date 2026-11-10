package com.example.taskmanager.service;

import com.example.taskmanager.entity.Task;
import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.mapper.TaskMapper;

import java.util.List;

/**
 * 任务业务服务接口
 *
 * 定义业务操作契约，Controller 依赖此接口而非实现类
 * 符合面向接口编程，便于测试、替换实现
 *
 * 所有方法都要求传当前登录用户 ID：
 * 任务归属是按用户隔离的，userId 不来自请求体，而来自 JWT 解析结果，
 * 这样前端无论怎么构造参数都碰不到别人的数据。
 *
 * 业务逻辑规则：
 *   1. 任务创建：状态默认待办(0)，优先级默认中(1)
 *   2. 状态流转：待办(0)→进行中(1)→已完成(2)，不可逆向跳跃
 *   3. 删除：任何状态都能删；高优先级任务要再校验一次登录密码；高降级用同一把锁
 *   4. 分页：默认每页10条，最大100条
 */
public interface TaskService {

    /**
     * 创建任务
     *
     * @param userId 当前登录用户ID
     * @param task   任务实体（需包含 title，可选 description、priority）
     * @return 创建后的任务实体（含自增 ID、创建/更新时间）
     * @throws BusinessException 标题为空、状态非法等业务异常
     */
    Task create(Long userId, Task task);

    /**
     * 根据 ID 查询当前用户的任务
     *
     * @param userId 当前登录用户ID
     * @param id     任务ID
     * @return 任务实体
     * @throws BusinessException 任务不存在或不属于当前用户
     */
    Task getById(Long userId, Long id);

    /**
     * 更新当前用户的任务
     *
     * @param userId   当前登录用户ID
     * @param task     任务实体（必须包含 id，其他字段选填）
     * @param password 登录密码；仅当把高优先级降成低/中时校验，其他情况可为 null
     * @return 更新后的任务实体
     * @throws BusinessException 任务不存在、状态非法、状态流转非法、降级未带密码或密码不正确
     */
    Task update(Long userId, Task task, String password);

    /**
     * 删除当前用户的任务
     *
     * @param userId   当前登录用户ID
     * @param id       任务ID
     * @param password 登录密码；只有删除高优先级任务时才校验，低/中可为 null
     * @throws BusinessException 任务不存在、高优先级任务未带密码或密码不正确
     */
    void delete(Long userId, Long id, String password);

    /**
     * 分页查询当前用户的任务列表
     *
     * @param userId   当前登录用户ID
     * @param pageNum  页码（从1开始，默认1）
     * @param pageSize 每页条数（默认10，最大100）
     * @param status   状态筛选（可选，null表示查询所有）
     * @return 分页结果对象
     */
    PageResult<Task> list(Long userId, int pageNum, int pageSize, Integer status);

    /**
     * 更新当前用户的任务状态
     *
     * @param userId    当前登录用户ID
     * @param id        任务ID
     * @param newStatus 新状态（0=待办, 1=进行中, 2=已完成）
     * @return 更新后的任务实体
     * @throws BusinessException 任务不存在、状态非法、状态流转非法
     */
    Task updateStatus(Long userId, Long id, Integer newStatus);

    /**
     * 获取当前用户的任务状态统计
     *
     * @param userId 当前登录用户ID
     * @return 各状态数量列表
     */
    List<TaskMapper.StatusCount> getStatusStatistics(Long userId);
}
