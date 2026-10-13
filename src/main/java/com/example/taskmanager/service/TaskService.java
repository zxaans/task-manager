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
 * 业务逻辑规则：
 *   1. 任务创建：状态默认待办(0)，优先级默认中(1)
 *   2. 状态流转：待办(0)→进行中(1)→已完成(2)，不可逆向跳跃
 *   3. 删除：仅允许删除待办状态任务
 *   4. 分页：默认每页10条，最大100条
 */
public interface TaskService {

    /**
     * 创建任务
     * 
     * @param task 任务实体（需包含 title，可选 description、priority）
     * @return 创建后的任务实体（含自增 ID、创建/更新时间）
     * @throws BusinessException 标题为空、状态非法等业务异常
     */
    Task create(Task task);

    /**
     * 根据 ID 查询任务
     * 
     * @param id 任务ID
     * @return 任务实体
     * @throws BusinessException 任务不存在
     */
    Task getById(Long id);

    /**
     * 更新任务
     * 
     * @param task 任务实体（必须包含 id，其他字段选填）
     * @return 更新后的任务实体
     * @throws BusinessException 任务不存在、状态非法、状态流转非法
     */
    Task update(Task task);

    /**
     * 删除任务
     * 
     * @param id 任务ID
     * @throws BusinessException 任务不存在、仅允许删除待办状态任务
     */
    void delete(Long id);

    /**
     * 分页查询任务列表
     * 
     * @param pageNum 页码（从1开始，默认1）
     * @param pageSize 每页条数（默认10，最大100）
     * @param status 状态筛选（可选，null表示查询所有）
     * @return 分页结果对象
     */
    PageResult<Task> list(int pageNum, int pageSize, Integer status);

    /**
     * 更新任务状态
     * 
     * @param id 任务ID
     * @param newStatus 新状态（0=待办, 1=进行中, 2=已完成）
     * @return 更新后的任务实体
     * @throws BusinessException 任务不存在、状态非法、状态流转非法
     */
    Task updateStatus(Long id, Integer newStatus);

    /**
     * 获取任务状态统计
     * 
     * @return 各状态数量列表
     */
    List<TaskMapper.StatusCount> getStatusStatistics();
}